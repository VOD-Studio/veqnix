<template>
  <div class="portal-dashboard" :class="{ 'dashboard-grid': !cloud, ink: theme.isInk }">
    <CloudDashboard v-if="cloud" :date="date" :greeting="greeting" :positions="positions" :loading="loading"
                  :error="error" :session="session" :shortcuts="shortcuts" :posts="posts" :loading-posts="loadingPosts"
                  :post-error="postError" :tasks="tasks" :flow-error="flowError"
                  @retry="$emit('retry')" @retry-posts="loadPosts" @retry-flows="loadFlows" @edit="edit"
                  @more="more.emit($event)" />
    <template v-else>
      <header class="welcome">
        <span><AppIcon name="calendar" :size="17"/> {{ date }}</span>
        <h1 id="home-title">{{ auth.isLoggedIn ? greeting + '，' + auth.displayName : '欢迎来到云门户' }}</h1>
        <p v-if="auth.isLoggedIn"><router-link to="/chat">你有 <b>{{ im.unreadTotal || 0 }}</b> 条未读消息</router-link>，<router-link to="/progress"><b>{{ pending.length }}</b> 项投递待跟进</router-link>。</p>
        <p v-else><router-link class="primary" to="/login">登录云门户</router-link>　<router-link to="/register">创建账号</router-link></p>
      </header>
      <section class="panel actions">
        <div class="hd"><h2 id="home-continue">{{ tasks.length ? '待处理' : '今日推荐' }} <b v-if="tasks.length">{{ tasks.length }}</b></h2>
          <button v-if="tasks.length > 2" @click="expanded = !expanded">{{ expanded ? '收起' : '全部待办' }} 〉</button>
        </div>
        <router-link v-for="task in visibleTasks" :key="task.key" class="item" :to="task.to">
          <span class="tile" :class="task.icon"><AppIcon :name="task.icon" :size="23"/></span>
          <div class="copy"><strong>{{ task.title }}</strong><small>{{ task.sub }}</small></div>
          <span class="cta">{{ task.cta }} <AppIcon name="arrow-right" :size="15"/></span>
        </router-link>
        <button v-if="flowError" @click="loadFlows">进度加载失败，点击重试</button>
      </section>
      <section id="services" class="panel services">
        <div class="hd"><h2 id="home-services">常用服务</h2><button @click="edit"><AppIcon name="edit" :size="15"/> 编辑</button></div>
        <nav aria-label="常用服务">
          <router-link v-for="s in shortcuts" :key="s.path" :to="s.path">
            <span class="tile" :class="s.icon"><AppIcon :name="s.icon" :size="23"/></span>{{ s.title }}
          </router-link>
          <button @click="more.emit($event.currentTarget)"><span class="tile grid"><AppIcon name="grid" :size="22"/></span>全部服务</button>
        </nav>
      </section>
      <section class="panel reads">
        <div class="hd"><h2>论坛精选</h2><router-link to="/forum">进入论坛 〉</router-link></div>
        <button v-if="postError" @click="loadPosts">论坛暂时无法加载，重新加载</button>
        <p v-else-if="!posts.length">{{ loadingPosts ? '加载中…' : '还没有精选帖子' }}</p>
        <router-link class="item" v-for="post in posts.slice(0,2)" :key="post.postId" :to="'/forum/'+post.postId">
          <img v-if="cover(post)" :src="cover(post)" alt="" loading="lazy">
          <div class="copy"><small>{{ remarks.displayNameOf(post.userId ?? post.authorId, post.nickName || post.authorNickName || post.userName || '站友') }}</small>
            <strong>{{ post.title }}</strong>
            <small><b>{{ post.boardName || '论坛' }}</b>　{{ post.likeCount || 0 }} 赞　{{ post.commentCount || 0 }} 回复</small>
          </div>
        </router-link>
      </section>
      <section class="panel">
        <div class="hd"><h2 id="home-jobs">近期机会</h2><router-link to="/jobs">全部职位 〉</router-link></div>
        <button v-if="error" @click="$emit('retry')">职位暂时无法加载，重新加载</button>
        <p v-else-if="!positions.length">{{ loading ? '加载中…' : '暂无开放职位' }}</p>
        <router-link v-for="(job, idx) in positions" :key="job.id" :data-job-id="job.id" class="item" :to="'/job/'+job.id">
          <span class="tile" :class="['gamepad','chart','briefcase'][idx]"><AppIcon name="briefcase" :size="21"/></span>
          <div class="copy"><strong>{{ job.name }}</strong><small>{{ [job.city,job.company,job.minWorkYears ? job.minWorkYears+' 年以上' : '经验不限'].filter(Boolean).join(' · ') }}</small></div>
          <b>{{ job.salaryRange }}</b>
        </router-link>
      </section>
    </template>
    <AppModal v-model="editing" title="编辑常用服务" width="min(560px,94vw)">
      <p>选择最多 7 项服务，按选择顺序排列。</p>
      <nav class="service-picker"><button v-for="s in catalog" :key="s.path" :aria-pressed="draft.includes(s.path)" :disabled="!draft.includes(s.path) && draft.length>=7" @click="toggle(s.path)">
        <CloudGlyph v-if="cloud" :name="s.name || s.icon" :size="34" />
        <span class="tile" :class="s.icon">{{ draft.includes(s.path) ? draft.indexOf(s.path)+1 : '+' }}</span>{{ s.title }}
      </button></nav>
      <template #footer><button @click="draft = defaults()">恢复默认</button><button class="primary save-services" @click="save">保存排序</button></template>
    </AppModal>
  </div>
</template>

<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import { useEventBus, useNow } from '@vueuse/core'
import { useRemarkStore } from '@/screen/app/store/remark'
import { useAuthStore } from '@/screen/app/store/auth'
import { useImStore } from '@/screen/app/store/im'
import { useThemeStore } from '@/screen/app/store/theme'
import { fetchMyApplicationFlows } from '@/screen/veqnix/api'
import { fetchHotForumPosts } from '@/screen/entities/forum/api'
import { resolveMediaUrl } from '@/screen/entities/forum/media'
import { imageVariant } from '@/utils/imageVariant'
import { phoneServices, phoneTabs } from '@/screen/shared/data/mobileNav'
import CloudGlyph from '@/screen/widgets/CloudGlyph.vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import AppModal from '@/screen/shared/ui/AppModal.vue'
import { inApp } from '@/screen/shared/native'
import CloudDashboard from './CloudDashboard.vue'

const props = defineProps({ positions: Array, loading: Boolean, error: String, session: Object })
defineEmits(['retry'])
const auth = useAuthStore()
const remarks = useRemarkStore()
const im = useImStore()
const theme = useThemeStore()
const cloud = computed(() => !inApp && theme.isCloud)
const now = useNow({ interval:60000 })
const date = computed(() => now.value.toLocaleDateString('zh-CN',{month:'long',day:'numeric',weekday:'long'}))
const greeting = computed(() => now.value.getHours()<12 ? '早上好' : now.value.getHours()<18 ? '下午好' : '晚上好')
const more = useEventBus('portal:more')
const catalog = [...phoneServices, ...phoneTabs.filter(t=> t.path!=='/'),{icon:'download',path:'/download',title:'下载应用'}]
const defaults = () => cloud.value
  ? ['/assistant','/jobs','/my-resumes','/game','/subscribe']
  : ['/jobs','/my-resumes','/progress','/assistant','/music','/subscribe','/game']
const key = computed(() => 'portal.services.v2.'+(auth.userInfo?.userId || 'guest'))
const selected = ref(defaults())
const editing = ref(false)
const draft = ref([])
watch([key, cloud], ([value]) => {
  selected.value = defaults()
  try {
    const list = JSON.parse(localStorage.getItem(value))
    if (Array.isArray(list)) selected.value = [...new Set(list)].slice(0,7)
  } catch { /* 使用默认服务 */ }
}, { immediate:true })
const shortcuts = computed(()=>selected.value.map(p=>catalog.find(s=>s.path===p)).filter(Boolean))
function edit(){ draft.value = [...selected.value]; editing.value = true }
function toggle(p){ draft.value = draft.value.includes(p) ? draft.value.filter(v=>v!==p) : [...draft.value,p] }
function save(){
  selected.value = draft.value
  try { localStorage.setItem(key.value,JSON.stringify(selected.value)) } catch { /* 当前页面仍生效 */ }
  editing.value = false
}

const posts = ref([])
const loadingPosts = ref(true)
const postError = ref(false)
async function loadPosts(){
  loadingPosts.value = true
  postError.value = false
  try { posts.value = (await fetchHotForumPosts()).slice(0,3) }
  catch { postError.value = true }
  finally { loadingPosts.value = false }
}
onMounted(loadPosts)
function cover(p){
  const raw = p.attachments?.find(a=>a.kind==='image' && a.url)?.url
  if (!raw) return ''
  const url = resolveMediaUrl(raw)
  return imageVariant(url,'s') || url
}
const pending = ref([])
const flowError = ref(false)
const expanded = ref(false)
let version = 0
async function loadFlows(){
  const id = ++version
  pending.value = []
  flowError.value = false
  if (!auth.isLoggedIn) return
  try {
    const rows = await fetchMyApplicationFlows()
    if(id === version) pending.value = rows.filter(r=>r.status==='WAITING_HUMAN' && r.currentNode!=='backgroundCheck')
  } catch { if(id === version) flowError.value = true }
}
watch(()=>auth.token, loadFlows, { immediate:true })
const tasks = computed(()=>{
  const rows = pending.value.map(f=>({key:f.flowId,icon:'briefcase',title:f.targetPosition || '投递进度',sub:f.currentNode==='writtenExam'?'在线笔试待完成':'简历信息待确认',cta:f.currentNode==='writtenExam'?'继续答题':'去确认',to:'/flow/'+f.flowId}))
  const c = im.conversations.find(c=>c.unreadCount>0)
  if(!cloud.value && auth.isLoggedIn && im.unreadTotal) rows.push({key:'chat',icon:'message',title:c?.groupId ? remarks.displayNameOf(c.directPeerUserId, c.groupName) : remarks.peerNameOf(c, '未读消息'),sub:im.unreadTotal+' 条消息尚未阅读',cta:'去回复',to:c?.groupId ? {path:'/chat',query:{groupId:String(c.groupId)}} : '/chat'})
  return rows
})
const visibleTasks = computed(()=>{
  const list = expanded.value ? [...tasks.value] : tasks.value.slice(0,2)
  if(!list.length) list.push({key:'jobs',icon:'briefcase',title:'探索最新职位',sub:'查看在招岗位和技能要求',cta:'看机会',to:'/jobs'})
  if(list.length<2) list.push(props.session ? {key:'ai',icon:'sparkles',title:props.session.sessionName || '智能助手',sub:'继续上次的对话',cta:'继续',to:{path:'/assistant',query:{sessionId:props.session.id}}} : {key:'forum',icon:'message',title:'门户论坛',sub:'看看大家正在讨论什么',cta:'看热帖',to:'/forum'})
  return list
})
</script>
<style scoped>
.dashboard-grid{--p:#6444eb;--text:#21233b;--weak:#5e637e;--paper:#fff;--rule:#e9ebf5;--tint:#efebff;display:grid;grid-template-columns:minmax(0,1.72fr) minmax(0,1fr);gap:20px;width:min(1200px,100% - 56px);margin:25px auto 42px;color:var(--text);text-align:left;line-height:1.55}
.dashboard-grid.ink{--p:#963d29;--text:#382819;--weak:#71624f;--paper:#fffcf7;--rule:#e9ddc9;--tint:#f5e6d8}
html[data-resolved-appearance='dark'] .dashboard-grid{--paper:#252435;--rule:#3f3f57;--text:#fafafa;--weak:#c7c7de;--p:#baabff;--tint:#3a3454}
a,button{color:inherit;text-decoration:none;cursor:pointer;font:inherit;border:0;background:none;padding:0}
a:focus-visible,button:focus-visible{outline:3px solid var(--p);outline-offset:2px}
.welcome{grid-column:1/-1;padding:38px 42px;min-height:222px;border-radius:24px;background:linear-gradient(90deg,#ede8ff 0%,#f0ebff 24%,transparent 51%),url('/images/portal-sky.webp') right 23% / min(85%,840px) auto no-repeat,#f0ebff;color:#22223d}
.ink .welcome{background:linear-gradient(90deg,#f4ecd9 10%,#f4ecd9dd 30%,transparent 65%),url('/images/lxq-ink-landscape.webp') right center/cover;color:#392b1d}
.welcome span,.hd,.hd button,.item,.cta,.primary{display:flex;align-items:center;gap:8px}
.welcome h1{margin:14px 0 10px;font-size:clamp(30px,3vw,42px);max-width:60%;line-height:1.35;overflow-wrap:anywhere;font-weight:750;color:inherit;letter-spacing:-1px}
.welcome p{margin:0;font-size:16px}.welcome span{font-size:14px}.welcome b{font-size:19px;color:#6444eb}
.panel{background:var(--paper);border:1px solid var(--rule);box-shadow:0 4px 20px #34325704;border-radius:21px;min-width:0;padding:20px 26px 15px}
.hd{justify-content:space-between;margin-bottom:6px}.hd h2{font-size:19px;margin:0;color:inherit;font-weight:700}
.hd button,.hd a,small{color:var(--weak);font-size:13px;min-height:24px}
b{color:var(--p)}h2 b,small b{font-size:13px;background:var(--tint);border-radius:7px;padding:2px 8px}
.item{min-height:84px;gap:15px;padding:10px 0}.actions .item{min-height:92px}.item+.item{border-top:1px solid var(--rule)}
.copy{flex:1;min-width:0}.copy>*{display:block;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}.copy strong{font-size:16px;margin:4px 0;color:inherit}
.cta,.primary{display:inline-flex;justify-content:center;border-radius:12px;min-width:104px;min-height:41px;padding:0 14px;color:var(--p);font-size:14px;font-weight:600;background:var(--tint)}
.actions .item:first-of-type .cta,.primary{background:#6546ec;color:white}.ink .cta,.ink .primary{background:#993821;color:white}
.services{padding-inline:14px}.services .hd{margin:0 12px 16px}
nav{display:grid;grid-template-columns:repeat(4,minmax(0,1fr));gap:20px 0}
nav>*{display:flex;align-items:center;flex-direction:column;gap:7px;font-size:13px;font-weight:550}
.tile{display:grid;place-items:center;height:46px;width:46px;border-radius:15px;color:#7144d8;background:#eee8ff;flex-shrink:0}
.file,.message{color:#3678d8;background:#e8f0ff}.music{color:#d74174;background:#ffe5ec}.mail{color:#1f799b;background:#e2f8ff}.chart{color:#138372;background:#def8ef}.briefcase{color:#d27511;background:#fff1dd}.grid{color:#526078;background:#edf1f7}
.reads .item{min-height:126px;gap:20px}.reads img{width:24%;height:92px;object-fit:cover;border-radius:14px}
.item:hover strong,nav>*:hover,.hd a:hover,.hd button:hover{color:var(--p)}
@media(max-width:950px){.dashboard-grid{grid-template-columns:minmax(0,1fr);width:calc(100% - 32px);gap:14px;margin-top:16px}.welcome{padding:28px;min-height:175px}.panel{padding:17px}.welcome h1{font-size:28px}.item{min-height:74px}}
@media(max-width:600px){.welcome{background-size:100% 100%,auto 125%;background-position:center,78% 35%;padding:19px 15px;min-height:152px}.welcome h1{font-size:22px;margin:9px 0}.welcome p,.welcome span{font-size:12px;max-width:55%}.welcome b{font-size:14px}.welcome .primary,.cta{min-width:auto;padding:0 10px;min-height:44px;font-size:13px}.cta svg{display:none}.panel{padding:12px 15px}.hd h2{font-size:17px}.hd button,.hd a{display:inline-flex;align-items:center;min-height:40px}.hd{margin:0}.tile{width:40px;height:40px;border-radius:13px}.actions .item,.item{gap:9px;min-height:74px}.copy strong{font-size:14px}.services{padding:10px 7px 18px}.services .hd{margin-bottom:8px}.reads .item{gap:12px;min-height:104px}.reads img{height:70px;order:2}.copy small,nav>*{font-size:12px}}
html[data-portal-theme='cloud'] .service-picker { padding-top: 18px; }
html[data-portal-theme='cloud'] .service-picker button { position:relative; color:var(--cloud-ink); gap:6px; padding:9px 0; border:1px solid transparent; border-radius:15px; }
html[data-portal-theme='cloud'] .service-picker button[aria-pressed='true'] { background:var(--portal-soft); border-color:var(--cloud-line); }
html[data-portal-theme='cloud'] .service-picker button .tile {
  position:absolute; left:55%; top:4px; width:20px; height:20px; border-radius:50%; border:1px solid var(--cloud-surface); font-size:12px;
}
html[data-portal-theme='cloud'] .save-services { box-shadow:var(--cloud-button-shadow); }
html[data-portal-theme='cloud'] .service-picker .tile { background: var(--cloud-soft); color: var(--cloud-link); }
html[data-portal-theme='cloud'] .service-picker [aria-pressed='true'] .tile,
html[data-portal-theme='cloud'] .save-services { background: var(--cloud-primary); color: white; }
html[data-portal-theme='cloud'] .service-picker button:disabled { opacity: .5; cursor: default; }
html[data-portal-theme='cloud'] .service-picker button:not(:disabled):hover { color: var(--cloud-link); }
</style>
