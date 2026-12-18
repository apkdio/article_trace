package com.articleTraceBack.Service;

import com.articleTraceBack.Utils.CurrentUser;

import lombok.extern.slf4j.Slf4j;
import com.articleTraceBack.Utils.BcryptUtils;
import com.articleTraceBack.exception.BusinessException;
import com.articleTraceBack.Utils.EmailNormalizer;
import com.articleTraceBack.Utils.PageUtil;
import com.articleTraceBack.Utils.RustFsUtil;
import com.articleTraceBack.Service.Support.ProfileGuard;
import com.articleTraceBack.mapper.AuthorApplyMapper;
import com.articleTraceBack.mapper.UserMapper;
import com.articleTraceBack.pojo.AuthorApply;
import com.articleTraceBack.pojo.PageBean;
import com.articleTraceBack.constant.RedisKeys;
import com.articleTraceBack.pojo.ProfileApply;
import com.articleTraceBack.pojo.User;
import com.articleTraceBack.pojo.WriterInfo;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import io.micrometer.common.util.StringUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import com.articleTraceBack.constant.ArticleState;

@Slf4j
@Service
public class UserServiceImpl implements UserService {
    private final StringRedisTemplate stringRedisTemplate;
    /** 默认昵称前缀与随机后缀字符集（去掉易混淆的 0/o/1/l） */
    private static final String NICKNAME_PREFIX = "文迹探索者";
    private static final String NICKNAME_CHARS = "abcdefghjkmnpqrstuvwxyz23456789";
    private static final int NICKNAME_SUFFIX_LEN = 6;
    private static final SecureRandom NICKNAME_RANDOM = new SecureRandom();
    @Value("${JWT.longTime}")
    private long longTime;
    @Value("${JWT.shortTime}")
    private long shortTime;
    private final UserMapper userMapper;
    private final RustFsUtil rustFsUtil;
    private final ArticleService articleService;
    private final AgentSessionService agentSessionService;
    private final AuthorApplyMapper authorApplyMapper;
    private final ProfileGuard profileGuard;
    private final ProfileApplyService profileApplyService;

    public UserServiceImpl(UserMapper userMapper,
                           RustFsUtil rustFsUtil,
                           StringRedisTemplate stringRedisTemplate, ArticleService articleService,
                           AgentSessionService agentSessionService, AuthorApplyMapper authorApplyMapper,
                           ProfileGuard profileGuard, ProfileApplyService profileApplyService) {
        this.userMapper = userMapper;
        this.articleService = articleService;
        this.rustFsUtil = rustFsUtil;
        this.stringRedisTemplate = stringRedisTemplate;
        this.agentSessionService = agentSessionService;
        this.authorApplyMapper = authorApplyMapper;
        this.profileGuard = profileGuard;
        this.profileApplyService = profileApplyService;
    }

    @Override
    public User findUserByName(String name) {
        QueryWrapper<User> queryWrapper = new QueryWrapper<>();
        queryWrapper.eq("username", name);
        User user = userMapper.selectOne(queryWrapper);
        if (user == null) {
            return null;
        }
        fillPicUrls(user);
        return user;
    }

    private void fillPicUrls(User user) {
        if (!StringUtils.isBlank(user.getUserPic())) {
            user.setUserPicSrc(rustFsUtil.getPciUrl(user.getUserPic()));
            user.setUserPicThumbSrc(rustFsUtil.getThumbUrl(user.getUserPic()));
        } else {
            user.setUserPicSrc("");
            user.setUserPicThumbSrc("");
        }
    }

    @Override
    public void userRegister(User user) {
        String encoderPass = BcryptUtils.encodePass(user.getPassword());
        LocalDateTime now = LocalDateTime.now();
        user.setCreateTime(now);
        user.setPassword(encoderPass);
        user.setEmail(EmailNormalizer.normalize(user.getEmail()));
        // 注册不要求填昵称，这里生成一个默认的（昵称允许重复，无需保证唯一）
        if (StringUtils.isBlank(user.getNickname())) {
            user.setNickname(genDefaultNickname());
        }
        if (userMapper.insert(user) != 1) {
            throw new BusinessException("注册失败！请重试！");
        }
    }

    /** 默认昵称：文迹探索者 + 6 位随机串，如「文迹探索者k7m2x9」 */
    private String genDefaultNickname() {
        StringBuilder sb = new StringBuilder(NICKNAME_PREFIX);
        for (int i = 0; i < NICKNAME_SUFFIX_LEN; i++) {
            sb.append(NICKNAME_CHARS.charAt(NICKNAME_RANDOM.nextInt(NICKNAME_CHARS.length())));
        }
        return sb.toString();
    }

    @Override
    public boolean update(User user, int type) {
        User newUser = new User();
        if (type == 0) {
            newUser.setNickname(user.getNickname());
            newUser.setEmail(EmailNormalizer.normalize(user.getEmail()));
            // 个签与昵称、邮箱同属「基本资料」；读者没有个签，传 null 时 MyBatis 会跳过该列
            newUser.setSignature(user.getSignature());
        } else if (type == 1) {
            String encodePass = BcryptUtils.encodePass(user.getPassword());
            newUser.setPassword(encodePass);
        } else {
            return false;
        }
        UpdateWrapper<User> updateWrapper = new UpdateWrapper<>();
        updateWrapper.eq("username", user.getUsername());
        newUser.setUpdateTime(LocalDateTime.now());
        return userMapper.update(newUser, updateWrapper) == 1;
    }

    @Override
    public void updateLoginTime(String name) {
        UpdateWrapper<User> updateWrapper = new UpdateWrapper<>();
        updateWrapper.eq("username", name)
                .set("last_login", LocalDateTime.now());
        userMapper.update(null, updateWrapper);
    }


    @Override
    public void updatePass(String username, String newPass, String oriPass) {
        // 把当前哈希写进 WHERE：两人同时改密时，后写者更新 0 行，
        // 而不是静默覆盖先写者的新密码（原先两端都返回成功）。
        String current = selectColumn(username, "password");
        if (current == null || !BcryptUtils.checkPass(oriPass, current)) {
            throw new BusinessException("oriPass", "原密码不正确，或已在其它设备改过，请重新登录后重试");
        }
        UpdateWrapper<User> updateWrapper = new UpdateWrapper<>();
        updateWrapper.eq("username", username)
                .eq("password", current)
                .set("password", BcryptUtils.encodePass(newPass))
                .set("update_time", LocalDateTime.now());
        if (userMapper.update(null, updateWrapper) != 1) {
            throw new BusinessException("oriPass", "密码已在其它设备修改，请重新登录后重试");
        }
    }

    /** 取单列字符串；用户不存在（或并发注销）时 selectObjs 为空，不能直接 getFirst 取 */
    private String selectColumn(String username, String column) {
        QueryWrapper<User> queryWrapper = new QueryWrapper<>();
        queryWrapper.eq("username", username).select(column);
        List<Object> values = userMapper.selectObjs(queryWrapper);
        if (values == null || values.isEmpty() || values.getFirst() == null) {
            return null;
        }
        return (String) values.getFirst();
    }

    @Override
    public ProfileUpdateResult updateProfile(User user) {
        User current = userMapper.selectById(user.getId());
        if (current == null) {
            return new ProfileUpdateResult(ProfileUpdateResult.Kind.REJECTED, "用户不存在", "nickname");
        }
        // 个签只开放给作者与站长：读者提交的直接丢弃，不写库、不进待审
        boolean nicknameChanged = !Objects.equals(current.getNickname(), user.getNickname());
        boolean signatureAllowed = current.getType() != CurrentUser.ROLE_READER;
        if (!signatureAllowed) {
            user.setSignature(null);
        }
        boolean signatureChanged = signatureAllowed && !Objects.equals(current.getSignature(), user.getSignature());
        if (!nicknameChanged && !signatureChanged) {
            // 只改了邮箱（或什么都没改）：不碰规则、不碰锁定期，走原来的路径
            return update(user, 0)
                    ? new ProfileUpdateResult(ProfileUpdateResult.Kind.UPDATED, null, null)
                    : new ProfileUpdateResult(ProfileUpdateResult.Kind.REJECTED, "修改失败！请重试！", "error");
        }
        String lockKey = RedisKeys.PROFILE_NICKNAME_LOCK + user.getId();
        if (Boolean.TRUE.equals(stringRedisTemplate.hasKey(lockKey))) {
            return new ProfileUpdateResult(ProfileUpdateResult.Kind.LOCKED, "昵称与个签 7 天内只能改一次", "nickname");
        }
        // 逐字段判定：格式类整单直接拒；内容类保留旧值、落待审，另一个字段照常生效
        StringBuilder pendingNote = new StringBuilder();
        if (nicknameChanged) {
            ProfileGuard.Verdict verdict = profileGuard.checkNickname(user.getNickname());
            if (verdict.kind() == ProfileGuard.Verdict.Kind.FORMAT) {
                return new ProfileUpdateResult(ProfileUpdateResult.Kind.REJECTED, verdict.reason(), "nickname");
            }
            if (verdict.kind() == ProfileGuard.Verdict.Kind.CONTENT) {
                String awaiting = user.getNickname();
                user.setNickname(current.getNickname());
                // baseValue 锚定提交时的旧值：站长批准时只在「昵称仍等于它」的条件下写回
                pendingNote.append(profileApplyService.submit(user.getId(), ProfileApply.TYPE_NICKNAME,
                                awaiting, current.getNickname())
                        ? "昵称已提交审核，通过后自动生效"
                        : "昵称已有一条待审申请，请等审核结果");
            }
        }
        if (signatureChanged) {
            ProfileGuard.Verdict verdict = profileGuard.checkSignature(user.getSignature());
            if (verdict.kind() == ProfileGuard.Verdict.Kind.FORMAT) {
                return new ProfileUpdateResult(ProfileUpdateResult.Kind.REJECTED, verdict.reason(), "signature");
            }
            if (verdict.kind() == ProfileGuard.Verdict.Kind.CONTENT) {
                String awaiting = user.getSignature();
                user.setSignature(current.getSignature());
                if (pendingNote.length() > 0) {
                    pendingNote.append("；");
                }
                pendingNote.append(profileApplyService.submit(user.getId(), ProfileApply.TYPE_SIGNATURE,
                                awaiting, current.getSignature())
                        ? "个签已提交审核，通过后自动生效"
                        : "个签已有一条待审申请，请等审核结果");
            }
        }
        if (!update(user, 0)) {
            return new ProfileUpdateResult(ProfileUpdateResult.Kind.REJECTED, "修改失败！请重试！", "error");
        }
        if (pendingNote.length() > 0) {
            return new ProfileUpdateResult(ProfileUpdateResult.Kind.PENDING, pendingNote.toString(), "pending");
        }
        stringRedisTemplate.opsForValue().set(lockKey, "1", RedisKeys.PROFILE_NICKNAME_LOCK_DAYS, TimeUnit.DAYS);
        // 撤旧待审必须在 PENDING 提前返回之后：这一轮刚 submit 的行不能被自己删掉。
        // 竞态（写库已落、旧待审还在时站长批准）由审核侧的 baseValue 条件写回闭合——字段已变就跳过
        profileApplyService.cancelPending(user.getId(), ProfileApply.TYPE_NICKNAME);
        profileApplyService.cancelPending(user.getId(), ProfileApply.TYPE_SIGNATURE);
        return new ProfileUpdateResult(ProfileUpdateResult.Kind.UPDATED, null, null);
    }

    @Override
    public UpdateUserPicResult updateUserPic(int userId, String newPic) {
        User user = userMapper.selectById(userId);
        if (user == null) {
            return new UpdateUserPicResult(false, null);
        }
        String oldPic = user.getUserPic();
        UpdateWrapper<User> updateWrapper = new UpdateWrapper<>();
        updateWrapper.eq("id", userId)
                .set("user_pic", newPic)
                .set("update_time", LocalDateTime.now());
        if (userMapper.update(updateWrapper) != 1) {
            return new UpdateUserPicResult(false, null);
        }
        return new UpdateUserPicResult(true, oldPic);
    }

    @Override
    public boolean setRedisToken(String username, String token, int type) {
        long expireTime;
        if (type == 1) {
            expireTime = longTime;
        } else {
            expireTime = shortTime;
        }
        try {
            String tokenKey = RedisKeys.loginToken(username);
            stringRedisTemplate.opsForValue().set(tokenKey, token, expireTime, TimeUnit.MILLISECONDS);
            return stringRedisTemplate.opsForValue().get(tokenKey) != null;
        } catch (Exception e) {
            log.error("set redis token failed", e);
            return false;
        }
    }

    @Override
    public boolean deleteRedisToken(String username) {
        String tokenKey = RedisKeys.loginToken(username);
        stringRedisTemplate.delete(tokenKey);
        return stringRedisTemplate.opsForValue().get(tokenKey) == null;
    }

    @Override
    public int countPublishedArticles(int uid) {
        return articleService.findAllArticlesWithConditions(uid, null, ArticleState.PUBLISHED, null);
    }

    @Override
    public WriterInfo findWriterInfoByUsername(String username) {
        if (StringUtils.isBlank(username)) {
            return null;
        }
        User user = findUserByName(username);
        if (user == null) {
            return null;
        }
        WriterInfo writer = new WriterInfo();
        writer.setId(user.getId());
        writer.setType(user.getType());
        writer.setWriterPicSrc(user.getUserPicSrc());
        writer.setWriterPicThumbSrc(user.getUserPicThumbSrc());
        writer.setPublishCount(countPublishedArticles(user.getId()));
        writer.setNickName(user.getNickname());
        writer.setSignature(user.getSignature());
        writer.setEmail(user.getEmail());
        return writer;
    }

    @Override
    public void removeUserLogo(String username) {
        User user = userMapper.selectOne(
                new QueryWrapper<User>().eq("username", username));
        if (user == null) {
            throw new BusinessException("用户不存在！");
        }
        String userPic = user.getUserPic();
        if (StringUtils.isBlank(userPic)) {
            throw new BusinessException("当前没有头像可重置！");
        }
        // 先清 DB 指向，成功后再删对象：反过来的话，写库失败会让 DB 指向一个已删除的对象，
        // 用户头像会变成裂图且自己恢复不了（与文章正文的处理保持一致）。
        UpdateWrapper<User> updateWrapper = new UpdateWrapper<>();
        updateWrapper.eq("username", username).set("user_pic", "");
        if (userMapper.update(updateWrapper) != 1) {
            throw new BusinessException("重置失败！");
        }
        if (!rustFsUtil.delete(userPic, "image")) {
            log.warn("user logo object delete failed, may be orphan: username={}, key={}", username, userPic);
        }
    }

    @Override
    public int findAllAccounts() {
        return Math.toIntExact(userMapper.selectCount(null));
    }

    @Override
    public User findUserByEmail(String email) {
        if (StringUtils.isBlank(email)) {
            return null;
        }
        QueryWrapper<User> queryWrapper = new QueryWrapper<>();
        queryWrapper.eq("email", EmailNormalizer.normalize(email));
        List<User> users = userMapper.selectList(queryWrapper);
        // 邮箱已有唯一约束，limit 1 仅作防御
        return users.isEmpty() ? null : users.getFirst();
    }

    @Override
    public void deleteUser(int id) {
        // 以删除瞬间库里的登录名为准：按 id + username CAS 删行，并发改名就重读重试，避免清错 Redis 键
        User user = userMapper.selectById(id);
        if (user == null) {
            throw new BusinessException("用户不存在！");
        }
        boolean deleted = false;
        for (int attempt = 0; attempt < 5; attempt++) {
            if (user == null) {
                throw new BusinessException("删除失败！");
            }
            QueryWrapper<User> queryWrapper = new QueryWrapper<>();
            queryWrapper.eq("id", id).eq("username", user.getUsername());
            if (userMapper.delete(queryWrapper) == 1) {
                deleted = true;
                break;
            }
            user = userMapper.selectById(id);
        }
        if (!deleted) {
            throw new BusinessException("删除失败！");
        }
        // 删行成功时 user 是被删行的最新快照：注销后要清 Redis 令牌，否则旧 Cookie 在 JWT 有效期内仍通过双校验
        deleteRedisToken(user.getUsername());
        // 账号注销后，同步清理该用户在 agent 侧的会话数据与归属索引
        agentSessionService.clearAll(String.valueOf(id));
        // 以及其作者申请：留着会变成没有对应用户的悬挂记录，
        // 站长列表里查不到申请人、角标也清不掉
        QueryWrapper<AuthorApply> applyWrapper = new QueryWrapper<>();
        applyWrapper.eq("user_id", id);
        int removed = authorApplyMapper.delete(applyWrapper);
        if (removed > 0) {
            log.info("removed author applies on user deletion: userId={}, count={}", id, removed);
        }
    }

    @Override
    public PageBean<User> findAllAccountsWithPage(int pageNum, int pageSize) {
        int offset = PageUtil.offset(pageNum, pageSize);
        PageBean<User> usersData = new PageBean<>();
        List<User> users = userMapper.findAllAccountsWithPage(offset, pageSize);
        for (User user : users) {
            if (!StringUtils.isBlank(user.getUserPic())) {
                user.setUserPicSrc(rustFsUtil.getPciUrl(user.getUserPic()));
                user.setUserPicThumbSrc(rustFsUtil.getThumbUrl(user.getUserPic()));
            }
        }
        usersData.setItems(users);
        return usersData;
    }

    @Override
    public void changeType(int userId, int type) {
        UpdateWrapper<User> updateWrapper = new UpdateWrapper<>();
        updateWrapper.eq("id", userId).set("type", type);
        if (userMapper.update(updateWrapper) != 1) {
            throw new BusinessException("变更失败，请稍后重试！");
        }
    }

    @Override
    public User findUserById(int userId) {
        return userMapper.selectById(userId);
    }
}
