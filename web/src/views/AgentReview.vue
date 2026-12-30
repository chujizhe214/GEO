<script setup>
import { computed } from 'vue'
import { draftTools, names, toolLabel } from '@/lib/useAutopilot'
import { displayTime } from '@/lib/format'
import AgentPolicy from './AgentPolicy.vue'
const props = defineProps(['report','run','panel','busy'])
defineEmits(['open'])
const insights = computed(() => props.report.analysis)
const intent = computed(() => props.report.intent)
const draft = computed(() => props.report.draft)
const tools = computed(() => draftTools(props.report))
const selected = computed(() => insights.value?.evidence.filter(m => intent.value?.refs.includes(m.fact.id)) || [])
const rank = n => n ? '第 ' + n + ' 名' : '—'
</script>
<template>
  <section v-if="panel===1 && run.parentId" class="paper audit-steps">
    <h2>验证前锁定草案 #{{run.parentId}}</h2>
    <p>本题不参与选策略或改写，复用原实验的完整草案、语料和检索数量。</p>
    <p v-if="report.similarity!=null">与已用题最接近的语义相似度为 {{report.similarity.toFixed(4)}}，达到 0.95 时停止。</p>
    <p>{{run.independent?'已通过新题检查。':run.reason || '正在比对历史问题…'}}</p>
    <small>草案 SHA-256　{{run.draftHash}}</small>
  </section>
  <section v-else-if="panel===1" class="paper audit-steps">
    <h2>{{intent?.need || '对照输入需求与原始资料'}}</h2>
    <p v-if="intent?.gap" class="gap">仍缺少的证据　{{intent.gap}}</p>
    <template v-if="insights">
      <h3>原文匹配</h3>
      <p class="sub">按本机语义相似度排列。分值只表示与题目的接近程度。蓝色编号表示 Agent 选用的原文。</p>
      <div v-for="m in (intent ? selected : insights.evidence.slice(0,3))" :key="m.fact.id" class="auto-quote">
        <b :class="{'primary-text':intent}">{{m.fact.id}}</b>
        <div>
          <p>{{m.fact.excerpt}}</p>
          <small>{{m.direct.concat(m.related).join('、') || '语义匹配'}}　·　{{m.similarity.toFixed(4)}}　·　
            <a :href="m.fact.url" target="_blank" rel="noopener noreferrer">{{m.fact.publisher}} ↗</a></small>
        </div>
      </div>
      <p v-if="intent && !selected.length">没有足够证据支持本次需求。</p>
      <UiFold>
        <template #title>全部 {{insights.evidence.length}} 条候选原文 · 原稿未出现的属性 {{insights.missing.slice(0,5).join('、') || '无'}}</template>
        <p v-for="m in insights.evidence" :key="m.fact.id">
          <b>{{m.fact.id}}　{{m.similarity.toFixed(4)}}</b>　{{m.fact.excerpt}}
          <a :href="m.fact.url" target="_blank" rel="noopener noreferrer">{{m.fact.publisher}} ↗</a>
        </p>
      </UiFold>
      <h3 class="archive-heading">历史联网回答</h3>
      <p>监测原题　{{insights.monitored}}</p>
      <p class="sub">下列 {{insights.observations}} 条回答中，{{insights.targetMentions}} 条提到 {{report.source.vehicle}}。这些历史样本仅用于分析选材。</p>
      <div class="audit-grid">
        <div>
          <h4>引用来源 · {{insights.domains.length}} 个域名</h4>
          <p class="sub">每条回答中同一域名计一次，点击查看引用页面。</p>
          <div v-for="d in insights.domains.slice(0,6)" :key="d.host" class="source-row">
            <a :href="d.sample.url" :data-hint="d.sample.title" target="_blank" rel="noopener noreferrer">{{d.host}} ↗</a>
            <span>{{d.count}} 条回答</span>
          </div>
          <UiFold v-if="insights.domains.length">
            <template #title>全部域名与样本编号</template>
            <p v-for="d in insights.domains" :key="d.host"><b>{{d.host}}</b> · {{d.count}} 条 · {{d.modes.join(' / ')}} · 样本 #{{d.answer}}</p>
          </UiFold>
        </div>
        <div>
          <h4>竞品与属性共现</h4>
          <p class="sub">同一句里的属性供选题参考，不能视作推荐原因。</p>
          <UiFold v-for="r in insights.rivals" :key="r.name">
            <template #title>{{r.name}}　{{r.mentions}} 条提及　{{r.aspects.join('、') || '无共现属性'}}</template>
            <p v-if="r.answer">回答 #{{r.answer}} 摘录　{{r.quote}}</p>
            <p v-else>本批回答没有提及该竞品。</p>
          </UiFold>
          <p v-if="!insights.rivals.length">本工作台没有配置竞品。</p>
        </div>
      </div>
    </template>
    <p v-else>原稿共 {{report.original.length}} 个片段，{{run.finishedAt?'资料匹配未完成。':'正在匹配可追溯的资料。'}}</p>
  </section>

  <section v-else-if="panel===2 && (report.policy || intent)" class="paper audit-steps">
    <AgentPolicy v-if="report.policy" :report="report" :run="run" :busy="busy" @open="$emit('open',$event)"/>
    <template v-if="intent">
      <h3 v-if="report.policy" class="archive-heading">单项策略试排</h3>
      <h2 v-else>{{intent.priority.length?'首选「'+names[intent.priority[0]]+'」':'保留原稿'}}</h2>
      <p>{{intent.reason}}</p>
      <p v-if="intent.priority.length>1" class="sub">初始优先顺序　{{intent.priority.map(t=>names[t]).join(' → ')}}</p>
      <p v-if="report.why && report.why!==intent.reason && report.why!==report.policy?.reason" class="gap">{{report.why}}</p>
    </template>
    <div v-if="report.options" class="option-grid">
      <div class="option labels"><span>策略</span><span>处理方式</span><span>本题</span><span>对照题</span></div>
      <div class="option" v-for="o in report.options" :key="o.tool" :class="{chosen:tools.includes(o.tool)}">
        <b>{{o.label}} <small v-if="tools.includes(o.tool)">{{tools.length>1?'组合成员':'已选'}}</small></b>
        <span>{{o.description}} <em v-if="o.blocked">{{o.blocked}}</em></span>
        <span>{{rank(o.position)}}</span><span>{{rank(o.control)}}</span>
      </div>
    </div>
    <p v-if="intent && report.result">原稿在本题排第 {{report.result.before.position}}，在对照题排第 {{report.result.control.before}}。只有前 {{report.source.k}} 条能送入模型。</p>
    <template v-if="!report.policy">
      <p class="sub">先排除证据不足、相同资料下曾被撤回、挤入无关对照题前列或使原稿跌出前列的方案。优先选能入围的方案，再按策略顺序和检索名次选择。横线表示没有试排。</p>
      <UiFold><template #title>固定对照题</template><p>{{report.control}}</p></UiFold>
    </template>
  </section>
  <section v-else-if="panel===3 && draft" class="paper audit-steps">
    <h2>{{draft.title.includes(toolLabel(tools)) ? draft.title : toolLabel(tools)+' · '+draft.title}}</h2>
    <p>{{draft.explanation}} 所有片段共用一个检索名额。</p>
    <div class="audit-grid">
      <div>
        <h3>原稿 · {{report.original.length}} 个片段</h3>
        <p><b>{{report.original[0].title}}</b></p>
        <p class="passage" v-for="(p,i) in report.original" :key="i">{{p.text}}</p>
      </div>
      <div>
        <h3 class="primary-text">实验草案 · {{draft.passages.length}} 个片段</h3>
        <template v-for="(p,i) in draft.passages" :key="i">
          <UiFold v-if="p.indexText">
            <template #title>片段 {{i+1}} 的检索文本 · 仅供检索使用</template>
            <p class="passage">{{p.indexText}}</p>
          </UiFold>
          <p class="passage">{{p.text}}</p>
        </template>
        <UiFold v-for="f in draft.facts" :key="f.id">
          <template #title>{{f.id}}　{{f.publisher}}　{{f.date}}</template>
          <p>{{f.excerpt}}</p><a :href="f.url" target="_blank" rel="noopener noreferrer">原始页面 ↗</a>
          <p><small>抓取于 {{displayTime(f.fetchedAt)}}<br>来源 SHA-256　{{f.sha256}}</small></p>
        </UiFold>
      </div>
    </div>
    <p class="sub">草案 SHA-256　{{run.draftHash}}</p>
  </section>
</template>
