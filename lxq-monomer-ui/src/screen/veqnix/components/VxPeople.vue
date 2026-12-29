<template>
  <div class="people">
    <input v-model.trim="keyword" class="vx-field" type="search" maxlength="30" placeholder="搜索昵称或账号" aria-label="搜索昵称或账号">
    <p v-if="busy" role="status">搜索中…</p>
    <button v-else-if="error" type="button" @click="retry++">读取失败，点击重试</button>
    <p v-else-if="!people.length">没有匹配的联系人</p>
    <button v-for="user in people" :key="user.userId" type="button" @click="$emit('select',user)">
      <VxAvatar :src="user.avatar" :name="user.nickName || user.userName" :size="42"/>
      <strong>{{ user.nickName || user.userName }}</strong>
      <small>{{ user.userName }}</small>
    </button>
  </div>
</template>
<script setup>
import { ref,watch } from 'vue'
import { fetchImUsers } from '@/screen/entities/im/api'
import { useAuthStore } from '@/screen/app/store/auth'
import VxAvatar from './VxAvatar.vue'
defineEmits(['select'])
const auth=useAuthStore()
const keyword=ref(''), people=ref([]), busy=ref(false), error=ref(false), retry=ref(0)
watch([keyword,retry,()=>auth.userInfo?.userId],([term,,id],_,clean)=>{
  let active=true
  busy.value=true
  error.value=false
  people.value=[]
  const timer=setTimeout(async()=>{
    try {
      const result=await fetchImUsers({keyword:term || undefined,pageNum:1,pageSize:30})
      if(active) people.value=(result.records||[]).filter(u=>String(u.userId)!==String(id))
    } catch {if(active)error.value=true}
    finally {if(active)busy.value=false}
  },180)
  clean(()=>{active=false;clearTimeout(timer)})
},{immediate:true})
</script>
<style scoped>
.people input{width:100%;padding:12px 16px}
.people button{display:flex;width:100%;align-items:center;gap:12px;text-align:left;border-bottom:1px solid var(--line);padding-block:11px;overflow-wrap:anywhere}
.people small{margin-left:auto;color:var(--sub)}
</style>
