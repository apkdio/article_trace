<script setup>
defineProps({
    active: {type: Boolean, default: false},
})
</script>

<template>
    <svg viewBox="0 0 24 24" :fill="active ? 'currentColor' : 'none'" stroke="currentColor"
         :stroke-width="active ? 1.2 : 1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
        <path d="M7 10v12H4a1 1 0 0 1-1-1v-10a1 1 0 0 1 1-1h3z"/>
        <path d="M7 10l4.2-6.6a1.6 1.6 0 0 1 2.9.9V9h4.6a2 2 0 0 1 2 2.4l-1.3 7.6A2 2 0 0 1 17.4 21H7"/>
    </svg>
</template>
