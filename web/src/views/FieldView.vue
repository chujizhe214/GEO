<script setup>
import ExperimentGuide from '@/components/ExperimentGuide.vue'
import { confirmAction } from '@/lib/confirm'
import WorkspaceScenarios from '@/components/WorkspaceScenarios.vue'
import { computed, ref, onMounted, onUnmounted } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { apiCall } from '@/api'
import { canOperate, state } from '@/store'
import { displayTime } from '@/lib/format'
import PageHeading from '@/components/PageHeading.vue'
import Icon from '@/components/Icon.vue'

const router=useRouter(), route=useRoute(), brand=state.brand.id
const history=ref([]), modes=ref([]), selected=ref([]), pages=ref([]), questions=ref([])
const orders=ref([]), order=ref(null), page=ref(), control=ref(), receipt=ref('')
const focus=ref(Number(route.query.study)), rounds=ref(3), error=ref(''), sending=ref(false)
const carUrl=ref('')
const carRows=computed(()=>data.value?.carRows?.filter(a=>a.carCited!=null && !a.error && a.q===current.value.selected && ['deepseek-web','qwen-native'].includes(a.mode)) || [])
const reportUrl=computed(()=>'/api/field/'+current.value.id+'/report?brandId='+brand)
const current=computed(()=>history.value.find(s=>s.id===focus.value))
const running=computed(()=>history.value.find(s=>s.running))
const data=computed(()=>current.value && JSON.parse(current.value.snapshot))
const topic=computed(()=>data.value?.topics.find(q=>q.id===current.value?.selected)?.topic)
const allowed=computed(()=>modes.value.filter(t=>t.ready && ['deepseek-web','qwen-native'].includes(t.id)))
const full=ref({}), inspect=ref(null)
const detail=computed(()=>full.value[inspect.value])
const names={'deepseek-web':'DeepSeek 联网','qwen-native':'千问百炼联网',deepseek:'DeepSeek 普通',qwen:'千问兼容接口'}
const samples=(id,stage)=>data.value.rows.filter(a=>a.q===id && a.stage===stage && !a.error)
const mention=rows=>rows.filter(r=>r.mentioned).length
const rank=a=>a.error?'无效':a.rank?'第 '+a.rank+' 位':a.mentioned?'提及未列位':'未提及'
function describe(rows) {
  const n=rows.length
  if(!n)return '尚无有效回答'
  const ranked=rows.filter(a=>a.rank)
  return mention(rows)+'/'+n+' · '+(ranked.length?'均位 '+(ranked.reduce((s,a)=>s+a.rank,0)/ranked.length).toFixed(2)+'（'+ranked.length+' 条）':'未列位')
}
function summary(id,source=data.value.rows) {
  const rows=source.filter(a=>a.q===id && a.stage!=='初筛')
  return [...new Set(rows.map(a=>a.mode+'|'+a.model))].map(key=>{
    const [mode,model]=key.split('|')
    const group=rows.filter(a=>a.mode===mode && a.model===model)
    const before=group.filter(a=>!a.error && a.stage==='发布前')
    const after=group.filter(a=>!a.error && a.stage==='发布后')
    const difference=after.length && before.length?100*(mention(after)/after.length-mention(before)/before.length):null
    return {key,mode,model,before,after,difference,failed:group.filter(a=>a.error).length,
      cited:after.filter(a=>a.matched.includes('CITED')).length,
      found:after.filter(a=>a.matched.some(k=>k==='CITED'||k==='SEARCH_RESULT')).length}
  }).sort((a,b)=>Number(b.mode.includes('-'))-Number(a.mode.includes('-')))
}
const groups=computed(()=>current.value?.selected?[
  {label:'目标问题',list:summary(current.value.selected)},{label:'对照题',list:summary(current.value.control)}]:[])
const adjusted=computed(()=>data.value?.rows.filter(a=>!a.error && (a.recordedMention!==a.mentioned || a.recordedRank!==(a.rank||0))) || [])
const countVehicle=arr=>arr.length?arr.filter(a=>a.vehicle).length+'/'+arr.length:'—'
const active=computed(()=>!!running.value || sending.value)
const checked=computed(()=>groups.value[0]?.list.filter(s=>s.mode.includes('-') && s.after.length) || [])
const verdict=computed(()=>{
  if (!current.value?.registeredAt)return '发布前先锁定问题和模型。初筛样本不计入发布前基线。'
  if (!checked.value.length)return '已登记发布，尚无有效的联网复测回答。'
  const total=checked.value.reduce((s,r)=>s+r.after.length,0)
  const cited=checked.value.reduce((s,r)=>s+r.cited,0)
  return total+' 条目标问题的联网复测回答中，'+cited+' 条明确标注这篇文章。'+(cited?'请核对引用原句，单次命中不能证明因果。':'尚无链接引用证据，不能把提及或排名变化归因于这次发布。')
})
function choose(id){
  focus.value=id
  inspect.value=null
  receipt.value=''
  carUrl.value=''
}
let timer, disposed=false, seq=0
async function load(){
  clearTimeout(timer)
  const mark=++seq
  try {
    const items=await apiCall('/api/field?brandId='+brand)
    if(disposed||mark!==seq)return
    history.value=items
    if(!current.value)choose(items[0]?.id)
  }catch(e){error.value=e.message}
  if(!disposed && mark===seq && running.value) timer=setTimeout(load,3200)
}
async function read(row){
  inspect.value=row.id
  if(detail.value)return
  try {
    const res=await apiCall('/api/responses?brandId='+brand+'&questionId='+row.q+'&limit=100')
    for (const x of res.items) full.value[x.id]=x
    if(!full.value[row.id])error.value='该记录不在最近 100 条回答中'
  }catch(e){error.value=e.message}
}
async function run(action){
  const n=2*rounds.value*selected.value.length
  const message={carBaseline:'核验最近三批完整的联网采集并锁定为第二次发稿前基线。',carAfter:'将用同题、同模型在两个平台复测三轮，共 12 次付费请求。',car:'将匿名读取这篇车家号文章。核对通过后永久关联当前实验，只统计核验后的新回答。',discover:'Agent 将读取 V2EX 公开求助帖，转述为最多三个中立监测问题并分三轮联网初筛。最多十次付费模型请求。',rewrite:'启动三轮私有改写和本地复测，最多 51 次付费调用。',verify:'将匿名核验工单中的公开页面，并登记本次验证结果。',before:'将发起 '+n+' 次付费请求建立独立基线。',after:'将发起 '+n+' 次付费请求复测相同问题。'}
  if (!await confirmAction('确认执行公网验证？', message[action]+'继续？', '继续执行'))return
  error.value='';sending.value=true
  try {
    const res=await apiCall('/api/field',{method:'POST',body:JSON.stringify({action,brandId:brand,id:focus.value,publicationId:page.value,controlId:control.value,
      modes:action==='carAfter'?['deepseek-web','qwen-native']:selected.value,rounds:action==='carAfter'?3:rounds.value,orderId:current.value?.orderId || order.value,deploymentId:receipt.value || null,carUrl:action==='car'?carUrl.value.trim():null})})
    choose(res.id)
  }catch(e){error.value=e.message}
  finally{await load();sending.value=false}
}
const legacy=state.brand.name==='小米汽车'
const loading=ref(legacy)
async function refresh() {
  if(!legacy)return
  error.value=''
  if(pages.value.length || running.value)return load()
  loading.value=true
  await load()
  try {
    const lab=await apiCall('/api/lab?brandId='+brand)
    pages.value=lab.pages.filter(p=>/YU7/i.test(p.body))
    questions.value=lab.questions.filter(q=>!/SUV/i.test(q.text))
    page.value=pages.value[0]?.id;control.value=questions.value.at(-1)?.id
    modes.value=(await apiCall('/api/bench?brandId='+brand)).choices
    selected.value=allowed.value.map(t=>t.id)
    if(canOperate())orders.value=(await apiCall('/api/orders?brandId='+brand)).orders.filter(o=>o.status==='已登记发布')
  } catch(e){error.value=e.message}
  finally{loading.value=false}
}
onMounted(refresh)
onUnmounted(()=>{disposed=true;clearTimeout(timer)})
const showGuide=computed(()=>!loading.value && !error.value && !pages.value.length && !running.value)
</script>

<template>
  <template v-if="!legacy">
    <PageHeading title="发布复测" desc="对照真实平台回答。知识库改写仅在本机生效，联网波动不能归因于本机优化。">
      <RouterLink class="button primary" to="/bench">多模型监测</RouterLink>
    </PageHeading>
    <div class="research"><WorkspaceScenarios/></div>
  </template>
  <template v-else>
  <PageHeading v-if="!showGuide || history.length" title="发布复测" desc="从公开求助帖选题。初筛、改稿实验和联网复测分别计算。">
    <UiAction class="button" :disabled="loading" @click="refresh"><Icon name="refresh"/>刷新</UiAction>
    <a v-if="current?.registeredAt && !current.running" :href="reportUrl+'&download=true'" download class="button">下载离线版</a>
    <a v-if="current?.registeredAt && !current.running" :href="reportUrl" target="_blank" rel="noopener" class="button primary">查看复测报告 ↗</a>
  </PageHeading>
  <div class="research">
    <p class="warn" role="alert" v-if="error">{{error}}</p>
    <section v-if="loading" class="paper" role="status">正在核对原稿与复测记录…</section>
    <ExperimentGuide v-else-if="showGuide"
      title="发布复测需要一篇小米 YU7 原稿" hint="在本机发布原稿后，从公开求助帖选题，比较发布前后的联网回答。" action="查看稿件" to="/writing" :refresh="!history.length ? refresh : undefined"
      :article="{label:'含 YU7 的本机文章', detail:'原稿正文需要包含 YU7。'}" :current="state.documents.length ? 1 : 0"
      flow="发布复测流程" :steps="['准备原稿','初筛问题','改写并发布','同题联网复测']"
      :empty-history="!history.length ? '暂无发布复测记录' : undefined" history-hint="开始实验后，可在这里核对选题和复测结果。"/>
    <section class="paper" v-else-if="canOperate() && (pages.length || running)">
      <UiFold class="config" :open="!history.length"><template #title>让 Agent 寻找低提及问题　<small>小米 YU7 · V2EX 公开选车求助</small></template>
        <div class="form">
          <label>改写原稿<WorkSelect searchable v-model="page" class="field-select"><WorkOption v-for="p in pages" :key="p.id" :value="p.id" :label="'P'+p.id+' '+p.title">P{{p.id}}　{{p.title}}</WorkOption></WorkSelect></label>
          <label>对照题<WorkSelect searchable v-model="control" class="field-select"><WorkOption v-for="q in questions" :key="q.id" :value="q.id" :label="'Q'+q.id+' '+q.text">Q{{q.id}}　{{q.text}}</WorkOption></WorkSelect></label>
          <UiAction class="button primary" :disabled="active || !control || !page" @click="run('discover')">开始选题</UiAction>
        </div>
        <small>最多新增 3 个真实来源的中立问题。每题独立采集三次，全部有效且最多提及一次才可选中。优先选择提及少、平均倒数排名低的问题。</small>
      </UiFold>
      <div class="notice" role="status" v-if="running">实验 #{{running.id}}　{{running.status}}　·　进行中</div>
    </section>
    <template v-if="current && data">
      <div class="record-tools">
        <label>实验记录
          <WorkSelect class="field-select picker" aria-label="实验记录" :model-value="focus" @change="choose(Number($event))">
            <WorkOption v-for="s in history" :value="s.id" :key="s.id">#{{s.id}}　{{displayTime(s.startedAt)}}</WorkOption>
          </WorkSelect>
        </label>
        <UiAction v-if="current.rewriteId" class="table-action" @click="router.push('/rewrite?study='+current.rewriteId)">查看三轮改稿</UiAction>
        <UiAction v-if="current.registeredAt" class="table-action" @click="router.push('/agent?field='+current.id)">交给 Agent 复盘</UiAction>
      </div>
      <section v-if="data.carRows?.length" class="paper">
        <div class="lineup"><h3>{{data.forumTitle?'汽车之家论坛':'第二次发布'}} · 独立实验</h3>
          <span>{{ data.carVerifiedAt?'正文核验通过':'发布前样本已锁定，等待核验公开文章' }}</span>
          <UiAction v-if="canOperate() && data.carVerifiedAt" class="button primary" :disabled="active" @click="run('carAfter')">双平台复测三轮</UiAction>
        </div>
        <div v-if="data.forumTitle" class="notice good">
          <a :href="data.carUrl" target="_blank" rel="noopener noreferrer">{{data.forumTitle}}</a>　·　{{displayTime(data.carVerifiedAt)}} 已通过未登录 Edge 从<a :href="data.forumListing" target="_blank" rel="noopener noreferrer">论坛列表</a>读取主帖并核对正文。直达链接可能受限。
        </div>
        <p>目标题 Q{{current.selected}} · {{topic?.prompt}}</p>
        <div class="scroll"><UiTable>
          <thead><tr><th>问题</th><th>平台</th><th>发稿前提及与排名</th><th>发稿后提及与排名</th><th>YU7 前 / 后</th><th>明确引用本稿</th></tr></thead>
          <tbody><template v-for="q in [current.selected,current.control]" :key="q">
            <tr v-for="m in summary(q,data.carRows)" :key="m.key">
              <td>{{q===current.selected?'目标':'对照'}} Q{{q}}</td><td>{{names[m.mode]}}<br><small>{{m.model}}</small></td>
              <td>{{describe(m.before)}}</td><td>{{m.after.length?describe(m.after):'待复测'}}</td>
              <td>{{countVehicle(m.before)}} → {{countVehicle(m.after)}}</td><td>{{m.after.length?m.cited+'/'+m.after.length:'—'}}</td>
            </tr>
          </template></tbody>
        </UiTable></div>
        <p v-if="data.forumTitle && carRows.length" class="notice">
          目标问题的 {{carRows.length}} 条复测回答中，{{mention(carRows)}} 条提及品牌，{{carRows.filter(a=>a.vehicle).length}} 条含 YU7，{{carRows.filter(a=>a.carCited).length}} 条明确引用本帖。样本量有限，不能将名次或提及变化直接归因于发布。
        </p>
        <small>本组记录与主站实验分开。排名只统计明确列位的回答。按具体文章链接核对直接引用，未发布或未采集显示待复测。</small>
        <p v-if="data.carRows.some(a=>a.error)" class="warn">存在失败记录，已排除。详见下方逐条回答。</p>
      </section>
      <section class="paper">
        <h3>主站发布前后 · {{current.status}}</h3>
        <p v-if="topic"><b>Q{{current.selected}}</b>　{{topic.prompt}}</p>
        <p class="notice" :class="{blocked:current.registeredAt && !data.pageVerified}">
          <b v-if="current.registeredAt && !data.pageVerified">公开页访问未通过 · {{data.proof?.split(' · ')[0]}}<br></b>
          {{verdict}}
        </p>
        <template v-for="(group,i) in groups" :key="group.label">
          <h4>{{group.label}}<small v-if="i">　Q{{current.control}}　{{data.controlText}}</small></h4>
          <div class="scroll" v-if="group.list.length"><UiTable>
            <thead><tr><th>平台与模型</th><th>发布前提及 · 排名</th><th>发布后提及 · 排名</th><th>变化（百分点）</th><th>YU7 提及 · 前 / 后</th><th>命中本页 / 明确引用</th></tr></thead>
            <tbody><tr v-for="m in group.list.filter(m=>m.mode.includes('-'))" :key="m.key"><td><b>{{names[m.mode] || m.mode}}</b><br><small>{{m.model}} {{m.failed?m.failed+' 次失败':''}}</small></td>
              <td>{{describe(m.before)}}</td><td>{{describe(m.after)}}</td><td>{{m.difference===null?'—':(m.difference>0?'+':'')+m.difference.toFixed(1)}}</td>
              <td>{{countVehicle(m.before)}} → {{countVehicle(m.after)}}</td>
              <td>{{m.mode.includes('-') && m.after.length ? m.found+' / '+m.cited:'—'}}</td>
            </tr></tbody>
          </UiTable></div><small v-else>等待建立基线</small>
        </template>
        <UiFold v-if="groups.some(g=>g.list.some(m=>!m.mode.includes('-')))">
          <template #title>其他模式的采集记录 · 不计入联网复测</template>
          <div v-for="g in groups" :key="g.label">
            <p v-for="m in g.list.filter(m=>!m.mode.includes('-'))" :key="m.key">{{g.label}} · {{names[m.mode] || m.mode}} · 发布前 {{describe(m.before)}} · 发布后 {{describe(m.after)}}</p>
          </div>
        </UiFold>
        <UiFold><template #title>品牌与车型分别核算 · {{adjusted.length}} 条识别结果有调整</template>
          <p>品牌统一匹配当前别名和明确编号的车型行，包含澎程系列。车型只检查回答是否出现 YU7。原始回答和采集时的计分保留。</p>
          <p class="muted-text">{{data.reviewAliases.join('、')}}</p>
          <p v-for="a in adjusted" :key="a.id">A{{a.id}} · 采集时{{a.recordedMention?(a.recordedRank?'第 '+a.recordedRank+' 位':'提及未列位'):'未提及'}}，复核后{{rank(a)}}　{{a.line}}</p>
        </UiFold>
        <p class="muted-text">排名只统计明确列位的回答，越小越靠前。仅比较有来源的联网模式。普通回答和缺少来源网址的兼容接口单列，不作为站点引用证据。无样本不记零。</p>
      </section>
      <section class="paper">
        <div class="lineup"><h3>选题依据</h3><span>DeepSeek 联网 · 初筛分开统计</span></div>
        <UiFold v-for="q in data.topics" :key="q.id">
          <template #title>Q{{q.id}}　<b v-if="q.id===current.selected">已选中　</b>{{q.topic.title}}　<small>提及 {{mention(samples(q.id,'初筛'))}} / {{samples(q.id,'初筛').length}}</small></template>
          <p><a :href="q.topic.url" target="_blank" rel="noopener noreferrer">查看公开求助原帖</a>　{{displayTime(q.topic.fetched)}}</p>
          <p>原文片段　{{q.topic.context}}</p><p>需求判断　{{q.topic.intent}}</p><p>中立转述　{{q.topic.prompt}}</p>
        </UiFold>
        <p class="muted-text">原帖用于识别需求，监测问题经匿名转述并统一推荐格式。采集回答来自真实模型调用。筛选结果只表示该轮样本，不代表所有平台的日常表现。</p>
      </section>
      <section v-if="topic" class="paper">
        <div class="lineup"><h3>发布与访问检查</h3>
          <span v-if="current.url">已登记工单 #{{current.orderId}}</span>
        </div>
        <p v-if="current.url"><a :href="current.url" target="_blank" rel="noopener noreferrer">{{current.url}}</a><br><small>登记时间　{{displayTime(current.registeredAt)}}　·　稿件 #{{current.articleId}}</small></p>
        <p v-if="data.receipt" class="muted-text">运营登记的部署回执　{{data.receipt}}</p>
        <p v-if="data.proof" class="notice" :class="data.pageVerified?'good':'warn'">{{data.proof}}</p>
        <p v-else class="muted-text">先采集基线，再从改稿中转存并审核文章。导出独立页面，部署后登记真实公共链接。部署、可访问、被检索和被引用分开验证。</p>
        <div v-if="canOperate()" class="lineup">
          <UiAction v-if="!current.rewriteId" :disabled="active" class="button" @click="run('rewrite')">执行三轮改写</UiAction>
          <a v-else :href="'/api/field/'+current.id+'/article?brandId='+brand" download="index.html">导出已审核文章页</a>
          <UiAction v-if="current.orderId" :disabled="active" class="button" @click="run('verify')">重新检查公开页</UiAction>
        </div>
        <UiFold v-if="current.orderId">
          <template #title>补充渠道与独立核验　{{data.carUrl?'已核验':'待发布'}}</template>
          <p v-if="data.carUrl"><a :href="data.carUrl" target="_blank" rel="noopener noreferrer">查看发布原文</a>　{{displayTime(data.carVerifiedAt)}} 已核验标题与正文。<br>
            核验后目标题的联网回答 {{carRows.length}} 条，{{carRows.length?'明确引用该文 '+carRows.filter(a=>a.carCited).length+' 条。':'等待新一轮采集。'}}
            <span v-for="a in carRows" :key="a.id"> A{{a.id}} {{a.carCited?'已引用':'未引用'}}</span></p>
          <template v-else-if="canOperate()">
            <UiAction v-if="!data.carRows?.length" :disabled="active" class="button" @click="run('carBaseline')">锁定最近三批双平台采集</UiAction>
            <p>在<a :href="reportUrl+'#4'" target="_blank" rel="noopener">复测报告</a>中复制审核稿标题和正文。用自己的<a href="https://chejiahao.autohome.com.cn/Default/WhatisCheJiahao" target="_blank" rel="noopener noreferrer">车家号</a>完成发布，保留引文编号并标注 AI 辅助。通过审核后粘贴公开链接。</p>
            <div class="lineup"><UiField class="input" type="url" v-model.trim="carUrl" aria-label="车家号文章链接" placeholder="https://chejiahao.autohome.com.cn/info/…"/>
              <UiAction class="button" :disabled="active || !carUrl" @click="run('car')">核验并关联</UiAction></div>
            <small>平台可能拒绝匿名读取。无法确认正文时不会登记。两处发布分别核算引用，原链接与原始记录保留。</small>
          </template>
        </UiFold>
        <UiFold v-if="canOperate() && !current.orderId && current.rewriteId">
          <template #title>绑定已登记的 ChatGPT Sites 工单</template>
          <p v-if="!orders.length">暂无已登记的公开链接。<UiAction class="table-action" @click="state.distributionTab='发布工单'; router.push('/distribution')">查看发布工单</UiAction></p>
          <div v-else class="form">
            <label>公开工单<WorkSelect class="field-select" v-model="order"><WorkOption v-for="o in orders" :key="o.id" :value="o.id">#{{o.id}} {{o.articleTitle}}</WorkOption></WorkSelect></label>
            <label>部署回执 · 可选<UiField class="input" v-model.trim="receipt" placeholder="appgdep_…"/></label>
            <UiAction class="button" :disabled="active || !order" @click="run('verify')">核对网页</UiAction>
          </div>
          <small>回执仅用于登记。若匿名访问被拒绝，会保留失败状态，仍可独立观察平台回答。</small>
        </UiFold>
        <template v-if="canOperate()">
          <h4>主站原题采集 · {{current.registeredAt?'发布后':'发布前'}}</h4>
          <div class="lineup">
            <label v-for="m in allowed" :key="m.id"><UiChoice :value="m.id" v-model="selected"/> {{names[m.id]}} · {{m.model}}</label>
            <WorkSelect class="field-select round-count" v-model="rounds" aria-label="轮数"><WorkOption v-for="n in 5" :key="n" :value="n">{{n}} 轮</WorkOption></WorkSelect>
            <UiAction class="button primary" :disabled="active || !selected.length" @click="run(current.registeredAt?'after':'before')">{{current.registeredAt?'同题复测':'建立基线'}} · {{rounds*selected.length*2}} 次</UiAction>
          </div>
          <small>每次同时问目标题和对照题，不附带文章、网址或品牌提示。新增复测会累计保留，按原模型和模式匹配。</small>
        </template>
      </section>
      <section class="paper">
        <h3>逐条回答与来源</h3>
        <div v-if="data.carRows?.length" class="records"><UiAction v-for="a in data.carRows" :key="a.id" @click="read(a)" :class="{picked:a.id===inspect}">
          <b>A{{a.id}}　Q{{a.q}}</b>　独立实验{{a.stage}} · 第 {{a.pass}} 轮<br><small>{{names[a.mode]}}　{{rank(a)}}　{{displayTime(a.at)}}</small></UiAction>
        </div>
        <h4 v-if="data.carRows?.length && !detail">主站历史回答</h4>
        <div v-if="!data.carRows?.some(a=>a.id===inspect)" class="records"><UiAction v-for="a in data.rows" :key="a.id" @click="read(a)" :class="{picked:a.id===inspect}">
          <b>A{{a.id}}　Q{{a.q}}</b>　{{a.stage}}　{{names[a.mode] || a.mode}}<br><small>{{displayTime(a.at)}}　{{rank(a)}} · {{a.links}} 链接</small></UiAction>
        </div>
        <template v-if="detail">
          <h4>A{{detail.id}} · {{detail.engine}}　{{detail.question}}</h4>
          <p v-if="detail.error" class="warn">{{detail.error}}</p>
          <UiAction class="button" @click="inspect=null">收起回答</UiAction>
          <p class="answer">{{detail.answer}}</p>
          <UiFold v-if="detail.citations?.length"><template #title>逐条核对 {{detail.citations.length}} 条来源</template>
            <p v-for="c in detail.citations" :key="c.id">{{c.origin==='CITED'?'标注引用':c.origin==='SEARCH_RESULT'?'检索候选':'正文链接'}}　
              <a v-if="/^https?:\/\//.test(c.url)" :href="c.url" target="_blank" rel="noopener noreferrer">{{c.title || c.url}}</a>
            </p>
          </UiFold>
        </template>
        <UiFold><template #title>选题、采集和核验日志</template><p v-for="(t,i) in data.audit" :key="i">{{t}}</p></UiFold>
      </section>
    </template>
    <WorkspaceGuide v-else-if="!canOperate() && pages.length" icon="globe" title="还没有复测记录" hint="运营发起实验后，你可以在这里查看选题和复测结果。"/>
  </div>
  </template>
</template>
<style src="./research.css"></style>
<style scoped>
.research .blocked{background:var(--orange-soft);color:var(--orange)}
.research .config{border:0;margin:0}
.config>.fold-title{font-size:15px;font-weight:650;padding:0}
.config small{font-weight:400}
.record-tools,.record-tools label{display:flex;align-items:center;flex-wrap:wrap;gap:8px 18px}
.record-tools{padding:12px 16px;border:1px solid var(--glass-stroke);border-radius:var(--radius);background:var(--glass-panel);box-shadow:var(--glass-shadow)}
.record-tools label{margin-right:auto;gap:8px;font-weight:600;color:var(--ink);max-width:100%}
.record-tools .work-select{font-weight:400}
.record-tools .table-action{font-size:13px}
.form{display:grid;grid-template-columns:minmax(0,1fr) minmax(0,1fr) auto;gap:12px;align-items:end;margin:16px 0}
label{font-size:13px;color:var(--muted);min-width:0}
.form .input{display:block;width:100%;max-width:100%;margin-top:4px;text-overflow:ellipsis}
.work-select.picker{width:min(100%,21rem)}
.work-select.round-count{width:min(100%,8rem)}
.scroll{overflow-x:auto;margin:12px 0;border-radius:16px;border:1px solid var(--glass-stroke);background:var(--glass-panel);scrollbar-width:thin}
.scroll tr:last-child td{border-bottom:0}
.scroll tbody tr:hover td{background:var(--glass-hover)}
table{width:100%;border-collapse:collapse;text-align:left;font-variant-numeric:tabular-nums}
td,th{white-space:nowrap;padding:9px 12px;border-bottom:1px solid var(--line)}
th{font-size:12px;font-weight:550;color:var(--muted);background:var(--glass-control)}
.records{display:grid;grid-template-columns:repeat(auto-fit,minmax(min(100%,265px),1fr));gap:10px;margin:16px 0;padding:0 2px 5px;max-height:320px;overflow:auto;scrollbar-width:thin}
.records button{font:inherit;border:1px solid var(--glass-stroke);border-radius:16px;background:var(--glass-control);box-shadow:var(--glass-highlight);padding:12px 14px;color:var(--ink);text-align:left;cursor:pointer}
.records b{font-size:13px;font-weight:600}
.records button:hover{background:var(--glass-hover)}
.records button.picked{color:var(--primary);background:var(--glass-raised);border-color:var(--accent)}
@media(max-width:760px){.form{grid-template-columns:minmax(0,1fr)}}
</style>
