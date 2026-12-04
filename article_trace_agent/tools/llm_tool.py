"""基于 OpenAI 兼容端点的 LLM / embedding 工厂。

默认连接本地 Ollama（http://localhost:11434/v1），也支持任意 OpenAI 兼容
服务商（云端或自建）：改 config/agent.yaml 与 config/chroma.yaml 里的
base_url / api_key / model，或用环境变量覆盖（见 tools/config_tool.py），
无需改代码。
"""

import os
import threading
import time
import urllib.request

from langchain_openai import ChatOpenAI, OpenAIEmbeddings

from tools.config_tool import load_config
from tools.log_tool import get_logger

logger = get_logger(name="llm_tool")

# 生成模型的连接参数取自 config/agent.yaml。该文件在 load_config 里已经应用过
# 环境变量覆盖，所以读 yaml 等价于「环境变量 > yaml > 内置默认值」。
# 注意：调用方只显式传 model / temperature，base_url 与 api_key 走的是下面两个默认值。
_llm_cfg = load_config("agent").get("llm", {})

_DEFAULT_BASE_URL = _llm_cfg.get("base_url") or "http://localhost:11434/v1"
_DEFAULT_API_KEY = _llm_cfg.get("api_key") or "ollama"
_DEFAULT_CHAT_MODEL = _llm_cfg.get("model") or "qwen2.5:7b"
_DEFAULT_EMBED_MODEL = os.environ.get("LLM_EMBED_MODEL", "bge-m3")


# ---------------------------------------------------------------------------
# LLM 可用性：配置齐全 + 端点可达
# ---------------------------------------------------------------------------

# 探活只判断「通不通」，超时压短，别拖慢首条回答
_PROBE_TIMEOUT = 1.5
_OK_TTL = 30.0      # 可用状态缓存：不必每条消息都探
_FAIL_TTL = 10.0    # 不可用缓存更短，恢复后尽快放行

_status_lock = threading.Lock()
_status_cache = {"at": 0.0, "enabled": False, "reason": ""}


def _config_gap() -> str:
    """配置校验：返回缺失项（空串表示已配置）。

    只看 yaml 原值，不认代码里的兜底默认——否则「没配」永远会被默认值掩盖。
    """
    if not (_llm_cfg.get("base_url") or "").strip():
        return "llm.base_url 未配置"
    if not (_llm_cfg.get("model") or "").strip():
        return "llm.model 未配置"
    return ""


def _probe() -> tuple[bool, str]:
    """探活：GET {base_url}/models，2xx 即视为可达（OpenAI 兼容端点通用）。"""
    url = _DEFAULT_BASE_URL.rstrip("/") + "/models"
    req = urllib.request.Request(url)
    if _DEFAULT_API_KEY:
        req.add_header("Authorization", f"Bearer {_DEFAULT_API_KEY}")
    try:
        with urllib.request.urlopen(req, timeout=_PROBE_TIMEOUT) as resp:
            return (200 <= resp.status < 300), f"HTTP {resp.status}"
    except Exception as e:
        return False, str(e)


def llm_status(force: bool = False) -> dict:
    """LLM 是否可用（已配置且端点可达），结果按状态缓存。

    问答/会话据此决定是否提供服务；检索与站内搜索不依赖 LLM，不受影响。
    """
    now = time.time()
    if not force:
        with _status_lock:
            ttl = _OK_TTL if _status_cache["enabled"] else _FAIL_TTL
            if now - _status_cache["at"] < ttl:
                return {"enabled": _status_cache["enabled"], "reason": _status_cache["reason"]}

    gap = _config_gap()
    if gap:
        enabled, reason = False, gap
    else:
        enabled, reason = _probe()

    with _status_lock:
        _status_cache.update(at=now, enabled=enabled, reason=reason)
    if not enabled:
        logger.warning("[LLM] unavailable: %s", reason)
    return {"enabled": enabled, "reason": reason}


def get_chat_model(
    model: str = _DEFAULT_CHAT_MODEL,
    base_url: str = _DEFAULT_BASE_URL,
    api_key: str = _DEFAULT_API_KEY,
    temperature: float = 0.3,
    **kwargs,
) -> ChatOpenAI:
    """返回一个连接到 OpenAI 兼容端点（默认 Ollama）的 ChatOpenAI 实例。"""
    logger.info(f"[Chat] init model={model}")
    return ChatOpenAI(
        model=model,
        base_url=base_url,
        api_key=api_key,
        temperature=temperature,
        **kwargs,
    )


def get_embedding_model(
    model: str = _DEFAULT_EMBED_MODEL,
    base_url: str = _DEFAULT_BASE_URL,
    api_key: str = _DEFAULT_API_KEY,
    **kwargs,
) -> OpenAIEmbeddings:
    """返回一个连接到 OpenAI 兼容端点（默认 Ollama）的 OpenAIEmbeddings 实例。"""
    logger.info(f"[Embed] init model={model}")
    return OpenAIEmbeddings(
        model=model,
        base_url=base_url,
        api_key=api_key,
        # Ollama 的 embedding 端点期望原始文本而非 token id，关闭长度检查。
        check_embedding_ctx_length=False,
        **kwargs,
    )


def stream_chat(messages: list, model: str = "", temperature: float = 0.3) -> any:
    """流式对话：生成器，随生成过程逐段产出文本块。"""
    m = model or _DEFAULT_CHAT_MODEL
    llm = get_chat_model(model=m, temperature=temperature, streaming=True)
    logger.info(f"[Stream] start model={m}")
    try:
        for chunk in llm.stream(messages):
            if chunk.content:
                yield chunk.content
    except Exception as e:
        logger.error(f"[Stream] failed: {e}")
        yield ""


def chat_once(messages: list, model: str = "", temperature: float = 0.3) -> str:
    """非流式对话：一次性返回完整回答文本。"""
    m = model or _DEFAULT_CHAT_MODEL
    llm = get_chat_model(model=m, temperature=temperature)
    logger.info(f"[Chat] start model={m}")
    try:
        resp = llm.invoke(messages)
        return getattr(resp, "content", "") or ""
    except Exception as e:
        logger.error(f"[Chat] failed: {e}")
        return ""
