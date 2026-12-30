<script setup>
import { computed, defineAsyncComponent, onUnmounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { apiCall } from '@/api'
import { canOperate } from '@/store'
import BrandLogo from '@/components/BrandLogo.vue'
import Icon from '@/components/Icon.vue'
import LensMark from '@/components/LensMark.vue'
import DialoguePanel from '@/components/DialoguePanel.vue'
import { displayTime } from '@/lib/format'
const AgentReply=defineAsyncComponent(()=>import('@/components/AgentReply.vue'))
const props=defineProps(['plan','brand','ready','screen'])
defineEmits(['expand'])
const route=useRoute(), router=useRouter(), base='/api/strategy/agent/lineup'
const apiQuery='?brandId='+props.brand.id
const single=computed(()=>({name:'defense',query:{brand:props.brand.name,plan:props.plan.id}}))
const history=ref([]), shelf=ref(null), item=ref(null), view=ref('ask'), question=ref(''), error=ref('')
const picked=ref(''), submitting=ref(false), waiting=ref(true), check=ref('old'), remoteBusy=ref(false)
const steps=[['ask','出题'],['select','选型'],['answer','验证'],['log','历史']]
const states={ASK:'等待补充',GAIN:'确认增益',KEEP:'未确认增益',REVERT:'回退',ABSTAIN:'放弃选型',REVIEW:'非独立题',ERROR:'未完成'}
const data=computed(()=>shelf.value?.payload ? JSON.parse(shelf.value.payload) : null)
const library=computed(()=>data.value?.research)
const split=computed(()=>!!data.value?.requirementRules)
const interactive=computed(()=>!!data.value?.dialogueRules)
const guarded=computed(()=>interactive.value&&data.value.dialogueRules.includes('\ndecision-'))
const dialogue=computed(()=>log.value?.dialogue)
const asking=computed(()=>item.value?.action==='ASK')
const pendingReplies=computed(()=>history.value.filter(r=>r.action==='ASK'))
const archived=computed(()=>data.value?.version!=='catalog-2' || (library.value && library.value.policy!=='review-3.0')
  || (split.value && !data.value.requirementRules.startsWith('needs-2\n'))
  || (interactive.value && !data.value.dialogueRules.startsWith('dialogue-2\n')))
const labels=computed(()=>interactive.value?{old:'按首问选型',auto:'追问后选型'}:split.value?{old:'原多源选型',auto:'需求拆解'}:library.value?{old:'原版官网',fixed:'完整官网',auto:'多源核验'}:{old:'原单型号稿',fixed:'新版固定型号',auto:'自主选型'})
const sources=computed(()=>Array.from(new Map((library.value?.articles||[]).map(a=>[a.url,a])).values()))
const products=computed(()=>library.value?.official || data.value?.products || [])
const product=code=>products.value.find(p=>p.code===code)
const shown=computed(()=>product(picked.value)||products.value[0])
const log=computed(()=>item.value?.question && item.value.payload ? JSON.parse(item.value.payload) : null)
const review=computed(()=>log.value?.review)
const needs=computed(()=>log.value?.requirements)
const needLabel=n=>n.kind==='OR'?(n.required?'替代 · 必选其一':'替代 · 可选'):n.required?'必要条件':'偏好'
const support={YES:'已证实',NO:'冲突',PARTIAL:'部分符合',UNKNOWN:'证据不足'}
const canCompare=computed(()=>!!log.value?.selectionEffect || !!log.value?.arms?.old)
const routeChoice=computed(()=>log.value?.route)
const chosen=computed(()=>product(log.value?.reserveCode||routeChoice.value?.choice))
const decision=computed(()=>log.value?.decision)
const delivered=computed(()=>arms.value[decision.value?.source])
const resultTitle={RESTORE:'恢复首问方案',USE:'采用追问后方案',WITHHOLD:'暂缓推荐'}
const rechecked=computed(()=>log.value?.events?.some(e=>e.message.includes('独立复查')))
const fixedEffect=computed(()=>{
  if(!log.value?.selectionEffect)return ''
  if(!arms.value.auto)return arms.value.old?.verified?'首问回答通过事实复核，追问后没有候选进入作答。':'没有符合要求的型号，本题保留对照记录。'
  if(split.value){
    const {old,auto}=arms.value
    if(!old)return auto.verified?'仅新策略选出产品并通过复核。':'新策略选出了产品，回答仍未通过复核。'
    if(old.reuse||auto.reuse)return '两组送入模型的资料相同，复用同一回答。'
    if(old.verified!==auto.verified)return '只有'+labels.value[auto.verified?'auto':'old']+'通过复核。'
    return auto.verified?'两组均通过复核，回答位次从'+formatRank(old)+'变为'+formatRank(auto)+'。':'两组均未通过复核。'
  }
  const a=arms.value.fixed,b=arms.value.auto
  if(library.value){
    if(!a)return b.verified?'完整官网组没有选型，多源组通过复核。':'完整官网组没有选型，多源组没有通过复核。'
    if(!Object.keys(review.value.additions).length)return '未加入新证据，复用完整官网组的结果。'
    if(a.reuse==='auto'||b.reuse==='fixed')return '两组送入模型的资料相同，复用同一回答。'
    if(a.verified!==b.verified)return b.verified?'仅多源组通过复核。':'仅完整官网组通过复核。'
    if(!a.verified)return '两组均未通过复核。'
  }
  if(!a)return ''
  if(!library.value && a.product===b.product)return 'Agent 仍选择了固定型号，两组沿用相同回答。'
  if(!a.verified && !b.verified)return '两组都没有通过复核，不能判定换型号带来提升。'
  if(a.verified!==b.verified)return b.verified?'仅自主选型通过复核。':'仅固定型号通过复核。'
  return '两组均通过复核，回答位次从'+formatRank(a)+'变为'+formatRank(b)+'。'
})
const completed=computed(()=>history.value.filter(r=>r.shelfId===shelf.value?.id && ['GAIN','KEEP','REVERT','ABSTAIN'].includes(r.action)))
const running=computed(()=>!!item.value && !item.value.finishedAt && !asking.value)
const locked=computed(()=>waiting.value || submitting.value || running.value || remoteBusy.value)
const arms=computed(()=>log.value?.arms || {})
// A successful citation audit is not proof that every requested application or platform works.
const reservations=computed(()=>{
  const selected=needs.value?.assessments.find(a=>a.code===(decision.value?.source==='old'?decision.value.original.code:chosen.value?.code))
  if(!selected)return []
  const unmet=selected.checks.filter(t=>t.state!=='YES').map(t=>needs.value.intent.items[t.id-1].label)
  const refs=selected.checks.filter(t=>t.state==='YES').flatMap(t=>t.refs.map(id=>quote(selected.code,id))).join(' ')
  const platforms=[['Mac',/mac(?:os)?|苹果电脑/i],['Windows',/windows|win(?:7|8|10|11)/i],['Linux',/linux/i],['iPad',/ipad/i],
    ['安卓',/android|安卓/i],['iOS',/\bios\b/i],['PPT',/ppt|powerpoint/i],['Excel',/excel/i]]
    .filter(([,re])=>re.test([item.value.question,...(dialogue.value?.turns||[]).map(t=>t.reply)].join(' '))&&!re.test(refs)).map(([label])=>label)
  return [unmet.length?'仍需核实　'+unmet.join('、'):'',
    platforms.length?'已证实项目的引用没有直接写明 '+platforms.join('、')+'，相关功能或兼容性仍需确认。':''].filter(Boolean)
})
const submitted=new Set()
const formatRank=a=>a?.side.result.rank ? '第 '+a.side.result.rank+' 位' : a?.side.result.vehicle ? '无编号' : '未提及'
const summary=a=>a.verified?'通过复核':a.side.position>props.plan.k?'未入围':a.side.result.invalid?'引用编号无效':a.audit?'复核未过':'缺少引用'
function quote(code,id){return product(code)?.facts.find(f=>f.id===id)?.excerpt || review.value?.additions[code]?.find(f=>f.id===id)?.excerpt}
function go(to){
  view.value=to
  window.scrollTo({top:0,behavior:'instant'})
}
function link(id){
  return {name:'defense',query:{...single.value.query,mode:'lineup',...(id?{case:String(id)}:{})}}
}
let timer, revision=0, closed=false
const fetchRow=id=>apiCall(base+'/'+id+apiQuery)
async function list(){
  const h=await apiCall(base+apiQuery+'&planId='+props.plan.id+'&digest='+props.plan.digest)
  history.value=h.history
  remoteBusy.value=h.busy
}
async function load(id,initial=false){
  const version=++revision
  clearTimeout(timer)
  try{
    if(initial)await list()
    const pending=history.value.find(x=>!x.action)
    if(!id && pending)id=pending.id
    const r=id?await fetchRow(id):null
    if(r && (props.plan.id!==r.planId || props.plan.digest!==r.digest))throw Error('当前资料与实验不一致，请返回所属资料版本。')
    const sid=r?.shelfId || (r?.action==='SEALED'?r.id:history.value.find(x=>x.action==='SEALED')?.id)
    const s=sid && shelf.value?.id!==sid ? await fetchRow(sid) : shelf.value
    if(version!==revision || closed)return
    if(s?.action==='SEALED')shelf.value=s
    const first=item.value?.id!==r?.id
    item.value=r
    error.value=''
    waiting.value=false
    if(r?.action==='ASK'){
      if(first||view.value==='ask')go('select')
      await list()
      if(remoteBusy.value)timer=setTimeout(()=>load(id,true),1200)
    }else if(r && !r.finishedAt){
      if(first)go(r.question?'select':'ask')
      timer=setTimeout(()=>load(id),1050)
    }else{
      await list()
      if(remoteBusy.value)timer=setTimeout(()=>load(id,true),1200)
      if(r?.question && (first || (view.value==='select' && submitted.has(id)))){
        check.value=library.value&&!split.value?'fixed':'old'
        go(canCompare.value?'answer':'select')
      }
      else if(!r?.question && initial)go('ask')
      if(r?.action==='ERROR')error.value=r.reason
    }
  }catch(e){
    if(!closed && version===revision){error.value=e.message;waiting.value=false}
  }
}
watch(()=>route.query.case,id=>{check.value='old';load(Number(id)||0,true)},{immediate:true})
onUnmounted(()=>{closed=true;revision++;clearTimeout(timer)})
async function send(freeze=false){
  if(locked.value||!canOperate())return
  submitting.value=true;error.value=''
  try{
    const body=freeze ? {brandId:props.brand.id,planId:props.plan.id,digest:props.plan.digest,referenceId:props.ready}
      : {brandId:props.brand.id,shelfId:shelf.value.id,stamp:shelf.value.stamp,question:question.value.trim()}
    const {id}=await apiCall(base+(freeze?'/dialogue':''),{method:'POST',body:JSON.stringify(body)})
    submitted.add(id)
    if(!freeze)question.value=''
    waiting.value=true
    await router.replace(link(id))
  }catch(e){error.value=e.message}
  finally{submitting.value=false}
}
async function respond({text,skip}){
  if(submitting.value||!asking.value||!canOperate())return
  const id=item.value.id
  const token=dialogue.value.token
  submitting.value=true;error.value=''
  try{
    await apiCall(base+'/'+id+'/reply',{method:'POST',body:JSON.stringify({brandId:props.brand.id,token,text,skip})})
    submitted.add(id)
    if(item.value?.id===id)await load(id)
  }catch(e){error.value=e.message}
  finally{submitting.value=false}
}
function startOver(){
  error.value='';picked.value=''
  if(route.query.case){
    waiting.value=true
    router.replace(link())
  }
  go('ask')
}
</script>

<template>
  <div class="defense range">
    <header class="def-top">
      <RouterLink to="/home"><LensMark/></RouterLink>
      <nav aria-label="多型号实验">
        <UiAction v-for="[id,name] in steps" :key="id" :aria-current="view===id?'step':undefined"
          :disabled="(id==='select'&&!item?.question) || (id==='answer'&&!canCompare) || (id==='ask'&&running&&!!item?.question)"
          @click="id==='ask'?startOver():go(id)">{{name}}</UiAction>
      </nav>
      <div><UiAction class="def-icon" :aria-label="screen?'退出全屏':'全屏'" @click="$emit('expand')"><Icon :name="screen?'contract':'expand'"/></UiAction>
        <RouterLink class="def-quiet" :to="single">单型号答辩</RouterLink></div>
    </header>
    <main class="def-wrap">
      <div class="def-context">
        <div><BrandLogo :brand="brand"/><b>{{brand.name}}</b><span>{{interactive?'Agent 交互选型':'Agent 多型号选型'}}</span></div>
        <small v-if="shelf">目录 #{{shelf.id}} · {{products.length}} 款 · {{shelf.stamp.slice(0,12)}}　{{displayTime(shelf.finishedAt)}}</small>
      </div>
      <div role="alert" class="def-error" v-if="error">{{error}} <UiAction class="def-quiet" @click="load(Number(route.query.case)||0,true)">重新读取</UiAction></div>
      <p class="def-live" v-if="waiting || running || submitting" role="status">
        {{submitting?'正在提交…':waiting?'读取实验记录…':item.status}}<span v-if="running && item.calls">　·　已发起 {{item.calls}} 次请求</span>
      </p>
      <template v-if="!waiting">
      <section v-if="view==='ask'" class="def-block">
        <p class="def-meta">{{data?.category || brand.industry}}　/　独立盲测</p>
        <h1>这次，哪一款更合适？</h1>
        <template v-if="shelf">
          <p class="def-intro" v-if="interactive">说说你怎么用，或现在遇到了什么困扰。Agent 只追问会影响选择的细节，再从 {{products.length}} 款产品中查证，比较补充需求前后的推荐。</p>
          <p class="def-intro" v-else-if="split">用自己的话描述需求。Agent 会先区分必要条件、偏好和可接受的替代方案，再从 {{products.length}} 款产品中查证。你可以核对每个取舍和两组原始回答。</p>
          <p class="def-intro" v-else-if="library">让老师描述使用场景。Agent 会比较 {{products.length}} 款产品，官网资料不足时查找外部评测，再用同一道题验证补充证据有没有帮助。</p>
          <p class="def-intro" v-else>让老师描述使用环境、预算和要求。Agent 会从 {{products.length}} 款产品里选出最有依据的一款，再和固定型号 {{plan.vehicle}} 做同题对照。</p>
          <RouterLink v-for="pending in pendingReplies" :key="pending.id" class="rg-pending" :to="link(pending.id)">继续回答 #{{pending.id}}　{{pending.question}}　↗</RouterLink>
          <UiForm class="def-panel def-ask" @submit.prevent="send(false)" v-if="canOperate()">
            <label for="line-question"><Icon name="lock"/> 目录和规则已冻结 · 请勿指定品牌或型号</label>
            <UiField multiline id="line-question" rows="3" v-model="question" :disabled="locked || archived" maxlength="500"
              placeholder="请用自己的话输入一道新的选购问题，可以要求按顺序推荐并说明理由。"
              @keydown.ctrl.enter.prevent="!$event.isComposing && send(false)"></UiField>
            <div class="def-line">
              <small v-if="archived">仅供历史复查，请返回最新目录出题。</small>
            <small v-else-if="guarded">最多追问两轮 · 可随时跳过 · 检索已锁定的资料，模型调用会产生费用</small>
            <small v-else-if="interactive">最多追问两轮 · 可随时跳过 · 联网检索和模型调用会产生费用</small>
              <small v-else-if="library">按需联网 · 最多 18 次模型请求 · 每组 1 个目标名额，取前 {{plan.k}} 条</small>
              <small v-else-if="data.version==='catalog-2'">每组只占 1 个目标名额，取前 {{plan.k}} 条。最多 10 次真实模型请求。</small>
              <small v-else>历史版仅供复查，请返回最新目录出题。</small>
              <UiAction variant="filled" class="def-primary" type="submit" :disabled="locked || archived || question.trim().length<4">开始自主选型 <Icon name="arrow"/></UiAction>
            </div>
          </UiForm>
          <div v-if="interactive" class="rg-context rg-method rg-interactive">
            <div><b>01　澄清需求</b><p>先判断哪些信息会影响选择。条件已经明确时直接检索。</p></div>
            <div><b>02　调整候选</b><p>分别按首问与补充后的需求检索官网和评测，逐项核实必要条件、偏好与替代方案。</p></div>
            <div v-if="guarded"><b>03　验证与回退</b><p>按完整需求核验两组回答。新方案退步时，只有通过最新核验的原方案才能恢复。</p></div>
            <div v-else><b>03　对照验证</b><p>两组用相同的最终需求作答，复核型号、引用和位次。效果退步时回退。</p></div>
          </div>
          <div v-else-if="split" class="rg-context rg-method">
            <div><b>01　先读问题</b><p>逐条摘录原话。锁定条件后才读取产品资料，避免迁就现有型号。</p></div>
            <div><b>02　逐项找证据</b><p>检索官网和评测。必要条件必须有依据，偏好缺证会注明，替代路径只选你允许的。</p></div>
            <div><b>03　同题对照</b><p>原多源选型和需求拆解共用证据。核对型号、引用与排名，有退步就回退。</p></div>
          </div>
          <div v-else-if="library" class="rg-context">
            <div><b>01　查官网</b><p>{{products.reduce((n,p)=>n+p.facts.length,0)}} 条资料，含官网技术参数、供电条件与标价。</p></div>
            <div><b>02　交叉核验</b><p>已核验 {{sources.length}} 个外部页面。发现缺口时补检，逐条比对型号、条件和出处。</p></div>
            <div><b>03　同题验证</b><p>比较原版官网、完整官网、多源核验。材料相同复用回答，无法证实则放弃。</p></div>
          </div>
          <div v-else class="rg-context">
            <div><b>01　检索</b><p>逐款匹配官网原文。目录中共 {{products.reduce((n,p)=>n+p.facts.length,0)}} 条证据，含页面标价。</p></div>
            <div><b>02　决策</b><p>比较候选规格，独立复查入围型号。记录证据和未满足的要求，必要时放弃选型。</p></div>
            <div><b>03　验证</b><p>原稿、新版固定型号与自主选型随机顺序作答。同材料复用，逐组复核。</p></div>
          </div>
          <UiFold class="def-sources rg-catalog">
            <template #title>查看已冻结的 {{products.length}} 款产品与官网原文</template>
            <div class="rg-pills">
              <UiAction v-for="p in products" :key="p.code" :aria-pressed="shown?.code===p.code" @click="picked=p.code">{{p.name}}</UiAction>
            </div>
            <article v-if="shown">
              <h2>{{shown.name}}　<small>{{shown.type}}</small></h2>
              <small>对照题第 {{shown.control}} 名 · {{shown.keys.length}} 个检索入口 · 页面标价不代表当前成交价</small>
              <p v-for="f in shown.facts" :key="f.id"><b>{{f.id}}</b>　{{f.excerpt}}</p>
              <a :href="shown.facts[0].url" target="_blank" rel="noreferrer">查看官网原页 ↗</a>
              <p class="def-foot">{{shown.facts[0].sha256}}</p>
            </article>
            <p v-for="reason in data.skipped" :key="reason" class="def-foot">{{reason}}</p>
          </UiFold>
          <UiFold v-if="library" class="def-sources rg-web">
            <template #title>查看 {{sources.length}} 个外部页面 · {{new Set(library.articles.map(a=>a.code)).size}} 款产品</template>
            <p>目录是检索起点。页面入库不等于通过证据复核，是否采用以每题原文对照为准。</p>
            <p v-for="s in sources" :key="s.url"><b>{{s.publisher}} · {{s.kind}}</b>　<a :href="s.url" target="_blank" rel="noreferrer">{{s.title}} ↗</a></p>
            <p v-for="reason in library.skipped" :key="reason" class="def-foot">{{reason}}</p>
          </UiFold>
        </template>
        <p class="def-intro" v-else>先从工作台官网读取同品类产品，锁定资料、检索规则与单型号对照稿。选型目录单独留档。</p>
        <div class="def-footer def-line">
          <UiAction v-if="archived && shelf" class="def-quiet" @click="startOver">回到最新目录</UiAction>
          <UiAction class="def-quiet" @click="go('log')">查看实验记录 · 当前目录 {{completed.length}} 题</UiAction>
          <UiAction v-if="ready && canOperate()" :class="shelf?'def-quiet':'def-primary'" :disabled="locked" @click="send(true)">{{shelf?'重新核验并冻结新版目录':'核验官网并冻结目录'}}</UiAction>
          <RouterLink v-else-if="!shelf" :to="single">先去冻结单型号对照稿 →</RouterLink>
        </div>
      </section>
      <section v-else-if="view==='log'" class="def-block">
        <p class="def-meta">历史记录　/　点击题目查看原始回答</p><h1>每一次选型，都能复查</h1>
        <p class="def-intro" v-if="shelf">当前目录完成 {{completed.length}} 题。相对{{labels.old}}确认增益 {{completed.filter(r=>r.action==='GAIN').length}} 题。放弃与回退均计入总数。</p>
        <div class="rg-history">
          <RouterLink v-for="r in history" :key="r.id" :to="link(r.id)" @click="Number(route.query.case)===r.id && go(r.question?(canCompare?'answer':'select'):'ask')">
            <b>#{{r.id}}</b><span>{{r.question||'目录快照 · '+(r.stamp?.slice(0,12)||r.status)}}</span>
            <small>{{r.product || '—'}}</small><strong>{{states[r.action] || (r.action==='SEALED'?'已冻结':r.status)}}</strong>
          </RouterLink>
        </div>
        <UiAction variant="filled" class="def-primary" :disabled="locked" @click="startOver">返回出题</UiAction>
      </section>
      <section v-else-if="item?.question" class="def-block">
        <p class="def-meta">#{{item.id}}　{{asking?'等待补充':submitted.has(item.id)||running?'本次提问':'历史回放'}}　/　{{item.model}}　·　{{item.calls}} 次请求</p>
        <h2 class="rg-question">{{item.question}}</h2>
        <DialoguePanel v-if="dialogue" :key="item.id" :trace="dialogue" :pending="asking" :busy="submitting || remoteBusy"
          :editable="canOperate()" :expanded="view==='select'" :before="product(dialogue.beforeRoute?.choice)?.name"
          :after="chosen?.name" :decided="!!dialogue.fingerprint" @reply="respond"/>
        <UiFold v-if="needs?.intent" class="rg-review rg-needs" :open="view==='select'">
          <template #title><b>需求拆解 · {{needs.intent.items.length}} 项</b>　<small>选型前锁定　{{needs.intentHash.slice(0,12)}}</small></template>
          <p>{{needs.intent.goal}}</p>
          <div v-for="n in needs.intent.items" :key="n.id" class="rg-need">
            <strong :class="['rg-kind',n.kind]">{{needLabel(n)}}</strong>
            <div>{{n.label}}<small>「{{n.quote}}」{{n.basis}}</small>
              <small v-if="n.options.length">可接受路径　{{n.options.join('　或　')}}</small>
            </div>
          </div>
          <p v-if="needs.omitted" class="rg-missing">尚需核实的硬性条件　{{needs.omitted}}</p>
          <p v-if="needs.indexed" class="def-foot">按用户原话片段恢复需求，保留整句核验。</p>
          <p v-if="needs.purchase?.length" class="rg-missing">购买范围　{{needs.purchase.join('、')}}。产品规格无法确认具体货源，购买前请核实。</p>
          <p v-if="needs.expanded?.length" class="def-foot">初选证据不足，按缺失条件补查了 {{needs.expanded.map(c=>product(c)?.name).join('、')}}。</p>
          <p v-if="needs.recheckNote" class="def-foot">{{needs.recheckNote}}</p>
          <p v-if="needs.baseline && !interactive" class="def-foot">原多源选型 · {{product(needs.baseline.choice)?.name||'暂不推荐'}}　{{needs.baseline.why}}</p>
          <UiFold v-for="a in needs.assessments" :key="a.code" class="rg-assessment"
            :open="view==='select' && a===needs.assessments[0]">
            <template #title>{{product(a.code)?.name}}　{{a.fulfilled}} / {{needs.intent.items.length}} 项已证实　·　{{chosen?.code===a.code?'入选':a.eligible?'可选':'未通过'}}</template>
            <p v-if="a.barrier" class="rg-missing">阻止推荐的原因　{{a.barrier}}</p>
            <div class="rg-need" v-for="test in a.checks" :key="test.id">
              <strong :class="test.state==='YES'?'rg-pass':'rg-missing'">{{support[test.state]}}</strong>
              <div>
                <b>{{needs.intent.items[test.id-1].label}}</b>
                <span v-if="test.branch" class="rg-pass">　采用「{{needs.intent.items[test.id-1].options[test.branch-1]}}」</span>
                <small>{{test.note}}</small>
                <small v-for="id in test.refs" :key="id">{{id}}　{{quote(a.code,id)}}</small>
              </div>
            </div>
          </UiFold>
          <small v-if="needs.fingerprint" class="rg-print">决策指纹　{{needs.fingerprint}}</small>
        </UiFold>
        <section class="rg-review" v-if="review?.official">
          <div class="def-line"><b>外部证据 · {{review.pairs.length}} 对通过核验</b><small>{{review.search||'正在分析资料缺口'}}</small></div>
          <p v-if="guarded">锁定 {{review.acceptedPages}} 个外部页面　·　召回 {{review.fragments}} 段原文　·　送审 {{review.proposed.length}} 对</p>
          <p v-else-if="review.query">搜索返回 {{review.returned}} 条线索　·　候选关联 {{review.acceptedPages}} 个页面（含已冻结页面）　·　送审 {{review.fragments}} 段原文</p>
          <UiFold :open="view==='select'">
            <template #title>查看查询、出处与未通过的原因</template>
            <p v-if="review.query">{{review.query}}</p>
            <p v-if="!guarded">官网候选　{{product(review.official.choice)?.name||'无匹配'}}　{{review.official.why}}</p>
            <p v-if="review.limits" class="rg-missing">{{review.limits}}</p>
            <p v-if="review.verdict">{{review.verdict}}</p>
            <p v-if="review.outcome">{{review.outcome}}</p>
            <article v-for="(pair,i) in review.pairs" :key="i">
              <strong>{{product(pair.code)?.name}} · {{pair.point}}</strong>
              <div class="def-grid">
                <div v-for="q in [pair.external,pair.corroboration]" :key="q.id" class="def-panel">
                  <a :href="q.url" target="_blank" rel="noreferrer">{{q.publisher}} · {{q.kind}} ↗</a>
                  <p>{{q.text}}</p><small>{{displayTime(q.at)}} · {{q.sha256.slice(0,12)}}</small>
                </div>
              </div>
            </article>
            <p class="def-foot">采用情况以送入模型的资料和事实复核为准。选择不同型号时，候选证据不会混用。</p>
            <p v-if="review.fingerprint" class="def-foot">证据指纹　{{review.fingerprint}}</p>
          </UiFold>
        </section>
        <template v-if="view==='select'">
          <p v-if="item.action==='REVIEW'" class="def-error">{{item.reason}}</p>
          <template v-if="routeChoice">
            <div class="rg-choice">
              <small>Agent 决策　·　{{products.length}} 款产品采用匿名编号比较</small>
              <h1>{{chosen?.name||'暂不推荐'}}</h1>
              <p>{{routeChoice.why}}</p>
              <p class="def-foot" v-if="interactive">按首问选型 {{product(dialogue?.beforeRoute?.choice)?.name||'无匹配'}}　→　追问后选型 {{chosen?.name||'放弃选型'}}</p>
              <p class="def-foot" v-else-if="split">原多源选型 {{product(needs?.baseline?.choice)?.name||'无匹配'}}　→　需求拆解 {{chosen?.name||'放弃选型'}}</p>
              <p class="def-foot" v-else-if="review">原版官网 {{product(review.previous?.choice)?.name||'无匹配'}}　→　完整官网 {{product(review.official?.choice)?.name||'无匹配'}}　→　多源核验 {{chosen?.name||'放弃选型'}}</p>
              <p class="def-foot" v-else-if="rechecked">初选 {{product(log.initialChoice)?.name||'无匹配'}}　→　独立核查 {{chosen?.name||'放弃选型'}}。复查时只提供入围产品的原文，不提供初选理由。</p>
            </div>
            <template v-if="!split">
            <h2>{{routeChoice.candidates.length?'候选比较':'需求核对'}}</h2><p class="def-foot">{{routeChoice.need}}</p>
            <div class="rg-candidates">
              <article class="def-panel" v-for="p in routeChoice.candidates" :key="p.code" :class="{'def-accent':chosen?.code===p.code}">
                <h2>{{product(p.code)?.name}}</h2>
                <p>{{p.reason}}</p>
                <p v-if="p.missing" class="rg-missing">待核实　{{p.missing}}</p>
                <UiFold open>
                  <template #title>{{p.code}} · 核对 {{p.refs.length}} 条原文</template>
                  <p v-for="id in p.refs" :key="id"><b>{{id}}</b>　{{quote(p.code,id)}}</p>
                  <a :href="product(p.code)?.facts[0].url" target="_blank" rel="noreferrer">官网原页 ↗</a>
                </UiFold>
              </article>
            </div>
            </template>
            <UiFold class="def-sources">
              <template #title>查看全部 {{products.length}} 款的 BGE 相关度与选型指纹</template>
              <p>相似度只用于检索排序，最终选择还需要符合原文和硬性要求。</p>
              <p v-for="r in routeChoice.retrieval" :key="r.code"><b>{{r.code}}</b>　{{product(r.code)?.name}}　{{r.similarity.toFixed(4)}}　{{quote(r.code,r.relevant[0])}}</p>
              <p class="def-foot">{{log.routeHash}}</p>
            </UiFold>
          </template>
          <div class="def-line def-footer" v-if="!asking">
            <UiAction class="def-quiet" :disabled="locked" @click="startOver">重新出题</UiAction>
            <UiAction variant="filled" class="def-primary" :disabled="!canCompare||running" @click="go('answer')">查看对照结果 <Icon name="arrow"/></UiAction>
          </div>
        </template>
        <template v-else>
          <div class="rg-choice">
            <small>{{interactive?'相对首问选型':split?'相对原多源选型':review?'相对原版官网':'相对原稿 #'+item.referenceId}}　/　{{states[item.action]||item.status}}</small>
            <h1 v-if="decision">{{delivered?.product || '暂缓推荐'}}</h1>
            <h1 v-else>{{chosen?.name || '暂不推荐'}}</h1>
            <p>{{item.reason || item.status}}</p>
            <p v-if="routeChoice&&!decision" class="def-foot">{{routeChoice.why}}</p>
            <UiAction class="def-quiet" @click="go('select')">查看 Agent 如何选型 <Icon name="chevron"/></UiAction>
          </div>
          <div class="rg-results" :class="{'rg-paired':split}">
            <article v-for="key in Object.keys(labels)" :key="key" class="def-panel" :class="{'def-accent':key===(decision?.source??'auto')}">
              <small>{{labels[key]}}</small>
              <template v-if="arms[key]">
                <h2>{{arms[key].product}}</h2>
                <p>检索第 {{arms[key].side.position}} 位　·　回答{{formatRank(arms[key])}}</p>
                <strong :class="arms[key].verified?'rg-pass':'rg-missing'">{{summary(arms[key])}}</strong>
                <small v-if="arms[key].reuse">　复用{{labels[arms[key].reuse]}}</small>
              </template>
              <p v-else>{{running?'核查中':log.selectionEffect?'无合适型号，未额外请求回答':'未完成'}}</p>
            </article>
          </div>
          <section v-if="decision" class="rg-final def-panel">
            <div class="def-line">
              <b>最终决策　{{resultTitle[decision.mode]}}</b>
              <strong v-if="delivered" class="rg-pass">{{delivered.product}}　{{formatRank(delivered)}}</strong>
            </div>
            <p v-if="decision.reserveCode">已核查偏好备选 {{chosen?.name}}，只采用有原文支持的结论。</p>
            <p v-if="needs?.expanded?.length">补查 {{needs.expanded.map(c=>product(c)?.name).join('、')}}，所有候选均按相同条件核验。</p>
            <p v-if="needs?.recheckNote">{{needs.recheckNote}}</p>
            <p v-if="needs?.purchase?.length" class="rg-missing">购买范围　{{needs.purchase.join('、')}}。请在下单前核实成色与渠道。</p>
            <div v-for="(gate,i) in [decision.original,decision.proposed]" :key="i" class="rg-gate">
              <span>{{i?'追问后':'首问'}} · {{product(gate.code)?.name||'无候选'}}</span>
              <span :class="gate.allowed?'rg-pass':'rg-missing'">{{gate.allowed?'可采用':'未采用'}}　{{gate.reason}}</span>
            </div>
            <UiFold v-if="delivered">
              <template #title>查看最终采用的回答 · {{labels[decision.source]}}</template>
              <div class="rg-answer" tabindex="0"><AgentReply :text="delivered.side.answer.answer"/></div>
            </UiFold>
            <small class="rg-print">决策指纹　{{log.decisionHash}}</small>
          </section>
          <aside v-if="reservations.length&&(!decision||delivered)" class="rg-notes">
            <b>{{labels[decision?.source||'auto']}}仍有待核实项</b>
            <p v-for="line in reservations" :key="line">{{line}}</p>
            <small>自动复核检查推荐依据。请逐条确认产品是否满足实际使用要求。</small>
          </aside>
          <p v-if="fixedEffect" class="rg-effect"><b>{{decision?'回退前的两组回答':interactive?'追问的效果':split?'需求拆解的效果':review?'外部证据的效果':'单看切换型号的效果'}}</b>　{{fixedEffect}}</p>
          <div class="def-line rg-check">
            <h2>核对回答和证据</h2>
            <div v-if="!split" class="rg-pills"><UiAction v-for="k in ['old','fixed']" :key="k" :aria-pressed="check===k" @click="check=k">对比{{labels[k]}}</UiAction></div>
          </div>
          <p v-if="interactive" class="def-foot">两组从同一目录出发，各自查证和选型。最终按同一份完整需求回答，材料相同则复用。排名只比较双方都通过复核的结果。</p>
          <p v-else-if="split" class="def-foot">两组共享官网目录、外部证据与作答规则，只改变需求判断和选型。放弃选型时不请求回答，排名只比较双方都通过复核的结果。</p>
          <p v-else-if="review" class="def-foot">{{check==='old'?'相对原版，包含官网参数和外部核验两项变化。':'两侧均有完整官网资料，右侧按需检索外部资料并交叉核验。'}}　回答中的编号不一定代表正面推荐，请结合复核判断。</p>
          <p v-else class="def-foot">{{check==='old'?'与上一版单型号知识库比较，包含检索与选型两项变化。':'两侧使用相同的官网目录、检索和整理规则，只改变是否允许切换型号。'}}　位次来自回答编号，负面提及也可能有编号，请以复核为准。</p>
          <div class="def-grid">
            <article class="def-panel rg-arm" v-for="key in [check,'auto']" :key="key">
              <template v-if="arms[key]">
                <h2>{{labels[key]}} · {{arms[key].product}}</h2>
                <p>{{arms[key].note}}</p>
                <UiFold v-if="arms[key].facts?.length">
                  <template #title>本题证据　{{arms[key].facts.length}} 条</template>
                  <p v-for="f in arms[key].facts" :key="f.id"><b>{{f.id}}</b>　{{f.excerpt}} <a v-if="f.terms.includes('交叉核验')" :href="f.url" target="_blank" rel="noreferrer">{{f.publisher}} ↗</a> <small v-if="arms[key].audit?.refs?.includes(f.id)">· 复核涉及</small></p>
                  <a :href="arms[key].facts[0].url" target="_blank" rel="noreferrer">查看来源 ↗</a>
                </UiFold>
                <div class="rg-answer" tabindex="0"><AgentReply :text="arms[key].side.answer.answer"/></div>
                <UiFold><template #title>送入模型的 {{arms[key].side.hits.length}} 条资料</template>
                  <article v-for="h in arms[key].side.hits" :key="h.passage.key">
                    <b>{{h.passage.key}}　{{h.passage.title}}</b>
                    <p>{{h.passage.text}}</p>
                    <a v-if="/^https?:\/\//.test(h.passage.url)" :href="h.passage.url" rel="noreferrer" target="_blank">查看资料 ↗</a>
                  </article>
                </UiFold>
              </template>
              <template v-else><h2>{{labels[key]}} · 放弃选型</h2><p>{{(key==='old'?(dialogue?.beforeRoute||review?.previous):key==='fixed'?review?.official:routeChoice)?.why}}</p></template>
            </article>
          </div>
          <UiFold class="def-sources"><template #title>核对实验时间线和判定依据</template>
            <p>每组使用 {{plan.corpus}} 条相同背景资料，目标文档只占一个名额。命中前 {{plan.k}}、确切型号与引用同段，并经同模型另一次事实核查通过，才记为有依据的结果。若两组均通过才比较编号位次。实验不更新公网或品牌官网。</p>
            <p>回答顺序　{{log.order.map(k=>labels[k]).join(' → ')}}</p>
            <p>与历史题最高相似度 {{log.similarity?.toFixed(3)}} · 目录指纹 {{item.stamp}}</p>
            <p v-for="(e,i) in log.events" :key="i">{{displayTime(e.time)}}　{{e.message}}</p>
          </UiFold>
          <div class="def-line def-footer"><UiAction class="def-quiet" @click="go('log')">全部实验</UiAction>
            <UiAction variant="filled" class="def-primary" :disabled="locked" @click="startOver">邀请老师再出一题 <Icon name="arrow"/></UiAction>
          </div>
        </template>
      </section>
      </template>
      <p class="def-foot rg-scope">本机知识库 · 真实模型请求 · 仅用于受控对照，不代表公网推荐率</p>
    </main>
  </div>
</template>

<style scoped>
.rg-final{margin:16px 0;overflow-wrap:anywhere}
.rg-final .def-line{flex-wrap:wrap;gap:8px}
.rg-final .fold-panel{margin:14px 0}
.rg-gate{display:grid;grid-template-columns:minmax(160px,25%) 1fr;gap:8px;margin:12px 0;font-size:.94rem;line-height:1.65}
.rg-gate>span:first-child{color:var(--muted)}
@media(max-width:660px){.rg-gate{grid-template-columns:1fr;gap:0}}
.range .def-context{margin-bottom:clamp(18px,2.5vh,30px)}
.range .def-ask .ui-field{margin:12px 0}
.range .def-ask{padding:24px}
.range .def-top .def-quiet{white-space:nowrap}
.rg-context,.rg-results,.rg-candidates{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:16px}
.rg-context{margin:30px 0 22px;gap:26px}
.rg-context div{border-left:2px solid var(--line);padding-left:16px}
.rg-context p,.rg-scope,.rg-candidates p,.rg-arm p{font-size:.93rem;color:var(--muted);margin:6px 0}
.rg-candidates p.rg-missing,.rg-missing{color:var(--orange)}
.rg-pass{color:var(--teal)}
.rg-choice{padding:18px 0 22px;margin-top:20px;border-top:1px solid var(--line)}
.rg-choice h1{font-size:clamp(1.7rem,2.8vw,2.4rem);margin:3px 0 6px}
.rg-choice .def-quiet{padding:0}
.rg-pills{display:flex;flex-wrap:wrap;gap:6px;padding:8px 0}
.rg-pills button{background:var(--glass-control);color:var(--ink);border:1px solid var(--glass-stroke);box-shadow:var(--glass-highlight),0 2px 8px rgb(0 0 0 / .04);border-radius:var(--pill);min-height:44px;font-size:.89rem;padding:7px 14px}
.rg-pills button[aria-pressed=true]{background:var(--ink);color:var(--surface)}
.rg-candidates b,.rg-catalog b,.rg-history b,.rg-arm b{color:var(--primary)}
.rg-history{margin:20px 0}
.rg-history a{display:grid;color:var(--ink);text-decoration:none;align-items:center;grid-template-columns:4em minmax(0,1fr) 8em 7em;gap:14px;border-top:1px solid var(--line);padding:16px 8px}
.rg-history a:hover{background:var(--surface-soft)}
.rg-history strong{text-align:right;font-size:.94rem}
.rg-scope{text-align:center;margin-top:30px}
.rg-question{max-width:52em;text-wrap:pretty}
.rg-pending{display:block;margin:12px 0;color:var(--primary);overflow-wrap:anywhere}
.rg-results .def-panel{padding:18px 22px}
.rg-results h2{margin:5px 0}
.rg-check{margin-top:24px}
.rg-effect{padding:14px 0;border-bottom:1px solid var(--line)}
.rg-review{border:1px solid var(--glass-stroke);background:var(--glass-panel);border-radius:20px;padding:18px 22px;margin:18px 0;overflow-wrap:anywhere;box-shadow:var(--glass-shadow)}
.rg-review p,.rg-web p{font-size:.94rem;line-height:1.65;margin:10px 0}
.rg-review .fold-panel{margin-top:12px}
.rg-review .fold-title{color:var(--primary);cursor:pointer;font-size:.93rem}
.rg-review .def-grid{margin:8px 0 18px}
.rg-review .def-panel{padding:16px}
.rg-answer{margin-top:12px;font-size:1rem;overflow-y:auto;line-height:1.9;max-height:510px;padding:14px 8px 12px 0;border-top:1px solid var(--line)}
.rg-arm .fold-panel article p{white-space:pre-wrap}
.rg-paired{grid-template-columns:repeat(2,minmax(0,1fr))}
.rg-need{display:grid;grid-template-columns:8.6em minmax(0,1fr);gap:12px;align-items:start;padding:12px 0;border-top:1px solid var(--line);font-size:.94rem;line-height:1.6}
.rg-need strong{font-size:.88rem;font-weight:600}
.rg-need small,.rg-print{display:block;color:var(--muted);font-size:.86rem;margin-top:3px}
.rg-kind.PREFER{color:var(--muted)}
.rg-kind.OR{color:var(--primary)}
.rg-assessment{padding:10px 0 2px;border-top:1px solid var(--line)}
.rg-assessment[open] .fold-title{margin-bottom:12px}
.rg-print{margin-top:16px}
.rg-notes{margin-top:16px;padding:14px 18px;background:var(--glass-control);border-radius:16px;line-height:1.6;box-shadow:var(--paper-edge)}
.rg-notes b{color:var(--orange)}
.rg-notes p{margin:6px 0;font-size:.94rem}
.rg-notes small{color:var(--muted)}
@media(max-width:850px){
  .rg-need{grid-template-columns:1fr;gap:3px}
  .rg-needs{padding:14px 16px}
  .rg-context,.rg-candidates,.rg-results{grid-template-columns:1fr}
  .rg-history a{grid-template-columns:3em 1fr auto;gap:8px}
  .rg-history a span{grid-column:1/-1;grid-row:1}
  .range .def-ask{padding:16px}
  .range .def-top .def-quiet{padding:0}
  .rg-answer{max-height:365px}
}
</style>
