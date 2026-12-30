<script setup>
import { computed, nextTick, onUnmounted, ref } from 'vue'
import Icon from '@/components/Icon.vue'
import { exportTrial } from '@/lib/exportTrial'
import LensMark from '@/components/LensMark.vue'
import { displayTime } from '@/lib/format'

const props = defineProps(['run', 'plan', 'action', 'round', 'brandLabel'])
const report = computed(() => props.run.snapshot ? JSON.parse(props.run.snapshot) : null)
const threshold = ref(5)
const sheet = ref(null)
const showing = ref(false)
const presentButton = ref(null)
const exitButton = ref(null)
const mode = computed(() => {
  if (props.run.scope) return props.run.scope
  if (props.run.mode === 'MANUAL') return '人工撤回'
  if (props.run.mode === 'INDEX') return '仅检索'
  return props.run.independent ? '独立新题' : '复核'
})
const rankText = result => !result.vehicle ? '未提及' : result.rank ? '第 ' + result.rank + ' 位' : '提及未列位'
const brandRanks = computed(() => props.round && ['Before','After'].map(side =>
  rankText({vehicle:props.round['brand'+side], rank:props.round['brandRank'+side]})))
const web = url => /^https?:\/\//i.test(url || '')

function leave() {
  if (!showing.value) return
  showing.value = false
  window.removeEventListener('keydown', key, true)
  nextTick(() => presentButton.value?.focus({preventScroll:true}))
}

function key(e) {
  if (document.querySelector('.pick-anchor.active,.dialog-pane')) return
  if (e.key === 'Escape') leave()
  if (e.key !== 'Tab' || !sheet.value) return
  const controls = [...sheet.value.querySelectorAll('button,.material-action,input[role=combobox],a[href],.output')]
    .filter(el => !el.disabled && el.getClientRects().length)
  const first = controls[0], last = controls.at(-1)
  if (e.shiftKey && document.activeElement === first) { e.preventDefault(); last.focus() }
  if (!e.shiftKey && document.activeElement === last) { e.preventDefault(); first.focus() }
}
async function present() {
  showing.value = true
  window.addEventListener('keydown', key, true)
  await nextTick()
  sheet.value.scrollTop = 0
  exitButton.value?.focus({preventScroll:true})
}
onUnmounted(leave)

// Model output stays plain text. Only citations present in this arm get a local link.
const columns = computed(() => report.value
  ? [report.value.before, report.value.after].map(arm => {
      const keys = new Set(arm.hits.map(h => h.passage.key))
      const parts = (arm.answer?.answer || '').split(/(\*\*[^*\n]+\*\*)/g).flatMap((block, i) => {
        const bold = i % 2 === 1
        const body = bold ? block.slice(2, -2) : block
        return body.split(/(\[[KPS]\d+\])/g).filter(Boolean).map(text => {
          const tag = text.slice(1, -1)
          const cite = /^\[[KPS]\d+\]$/.test(text)
          return { text, tag, cite, bold, linked: cite && keys.has(tag) }
        })
      })
      return { ...arm, parts }
    })
  : [])
const sourceId = (side, key) => 'evidence-' + props.run.id + '-' + side + '-' + key
async function openSource(side, key) {
  const source = document.getElementById(sourceId(side, key))
  if (!source || !sheet.value?.contains(source)) return
  for (let node=source.parentElement; node; node=node.parentElement) {
    if (node.classList.contains('fold-panel')) node.dispatchEvent(new Event('reveal'))
  }
  await nextTick()
  source.focus({preventScroll:true})
  source.scrollIntoView({block:'start'})
}
</script>

<template>
  <div ref="sheet" class="trial-sheet result-title" :class="{presenting:showing}"
       :role="showing?'dialog':undefined" :aria-modal="showing||undefined" aria-label="实验结果">
    <header v-if="showing" class="presentbar">
      <div class="report-brand">
        <strong><LensMark/></strong>
        <span>受控实验 #{{run.id}}</span>
        <small>{{plan.vehicle}}　每组取前 {{plan.k}} 条</small>
      </div>
      <UiAction ref="exitButton" class="button" @click="leave"><Icon name="close"/>退出全屏 <kbd>Esc</kbd></UiAction>
    </header>

    <article class="experiment-report">
      <div class="lineup trial-meta">
        <div class="tags">
          <slot v-if="!showing"/>
          <span class="report-mode">{{mode}}</span>
          <small>{{displayTime(run.startedAt)}}　{{run.model}}　{{run.calls}} 次请求</small>
        </div>
        <div class="tags">
          <UiAction v-if="run.finishedAt && report" class="button small export" @click="exportTrial(sheet,run,plan)"><Icon name="download"/>导出实验</UiAction>
          <UiAction v-if="!showing && report" ref="presentButton" class="button small primary" @click="present"><Icon name="expand"/>全屏对比</UiAction>
        </div>
      </div>
      <h4 v-if="run.question" class="trial-question">{{run.question}}</h4>
      <p v-if="run.eligibility && run.eligibility !== '新题'" class="muted-text">{{run.eligibility}}</p>
      <div class="editor-note" aria-live="polite" :class="{rejected:['ERROR','REJECT','ROLLBACK','REVERT'].includes(run.action),passed:['ACCEPT','ACTIVATE'].includes(run.action)}">
        <b><Icon :name="run.mode==='MANUAL'?'user':'orbit'"/>{{run.mode==='MANUAL'?'运营':'Agent'}} {{action || run.status}}</b>
        <span>{{run.reason || '正在检索并核对材料，结果将保留在这条记录中。'}}</span>
        <small :data-hint="run.digest">本机受控　{{report?.order || run.status}}　{{run.digest.slice(0,8)}}</small>
        <div class="audit-key" v-if="report?.audit">
          <strong>{{report.audit.pass?'复核通过':'复核未通过'}}</strong>{{report.audit.reason}}
        </div>
      </div>
      <div v-if="!run.finishedAt" class="progress3" role="status" aria-label="等待运行结果"><i/></div>

      <template v-if="report">
        <div class="vs comparison">
          <section v-for="(arm,i) in columns" :key="i" class="tinted arm" :class="{candidate:i}">
            <div class="lineup arm-header">
              <h3><span class="arm-letter">{{i?'B':'A'}}</span>{{i?'优化后':'优化前'}} <small>{{i?(plan.draftLabel || '候选 V'+plan.version):'原稿'}}</small></h3>
              <span class="chosen">{{arm.position<=plan.k?'入选':'未入选'}} Top {{plan.k}}</span>
            </div>
            <div class="measures" :class="{'with-brand':brandRanks}">
              <div :class="{delta:i && arm.position !== report.before.position}"><small>目标页检索</small><b>第 {{arm.position}} 名</b></div>
              <div v-if="brandRanks" :class="{delta:i && brandRanks[0]!==brandRanks[1]}"><small>{{brandLabel}} 编号位次</small><b>{{brandRanks[i]}}</b></div>
              <div v-if="arm.result" :class="{delta:i && report.before.result && rankText(arm.result)!==rankText(report.before.result)}"><small>{{plan.vehicle}} {{run.scope?'编号位次':'位次'}}</small><b>{{rankText(arm.result)}}</b></div>
              <div v-if="arm.result" :class="{delta:i && arm.result.cited !== report.before.result?.cited}"><small>目标页引用</small><b>{{arm.result.cited?'已引用':'未引用'}}</b></div>
            </div>
            <div class="arm-body" :data-label="i?'B　优化后':'A　优化前'">
              <small class="arm-materials">
                <span>相似度 {{arm.score.toFixed(4)}}</span>
                <span>资料 {{arm.hits.map(h=>h.passage.key).join('　')}}</span>
              </small>
              <div v-if="arm.answer" class="answer output" tabindex="0" :aria-label="i?'优化后回答':'优化前回答'">
                <template v-for="(piece,j) in arm.parts" :key="j">
                  <a v-if="piece.linked" class="doc-ref" :class="{targetref:piece.tag===plan.target}"
                     :href="'#'+sourceId(i,piece.tag)" :data-hint="'定位资料 '+piece.tag" @click.prevent="openSource(i,piece.tag)">{{piece.text}}</a>
                  <span v-else-if="piece.cite" class="warn">{{piece.text}}</span>
                  <strong v-else-if="piece.bold">{{piece.text}}</strong>
                  <template v-else>{{piece.text}}</template>
                </template>
              </div>
              <p v-if="arm.answer" class="citation-status">
                <small>有效引用　{{arm.answer.cited.join('、') || '无'}}　{{arm.result.supported?'产品与目标引用同段':''}}</small>
                <span v-if="arm.answer.invalid.length" class="warn">　无效编号 {{arm.answer.invalid.join('、')}}</span>
              </p>
              <UiFold v-if="arm.answer">
                <template #title>查看回答原文</template>
                <div class="answer raw-answer">{{arm.answer.answer}}</div>
              </UiFold>
              <UiFold>
                <template #title>{{arm.answer?'送入模型的资料':'检索入选资料'}}　{{arm.hits.length}} 条</template>
                <div v-for="h in arm.hits" :key="h.passage.key" class="source" tabindex="-1" :id="sourceId(i,h.passage.key)">
                  <b>{{h.passage.key}}　{{h.passage.title}}</b><br><small>{{h.score.toFixed(5)}}　{{h.passage.kind}}</small>
                  <p>{{h.passage.text}}</p>
                  <UiFold v-if="h.passage.indexText" class="search-key">
                    <template #title>查看命中的检索文本（仅用于匹配）</template>
                    <p>{{h.passage.indexText}}</p>
                  </UiFold>
                  <a v-if="web(h.passage.url)" :href="h.passage.url" target="_blank" rel="noopener noreferrer">查阅来源 ↗</a>
                </div>
              </UiFold>
            </div>
          </section>
        </div>

        <section v-if="report.audit?.refs.length" class="audit">
          <UiFold>
            <template #title>核查模型复核所用原文　{{report.audit.refs.join('、')}}</template>
            <p v-for="f in plan.facts.filter(s=>report.audit.refs.includes(s.id))" :key="f.id">
              <a v-if="web(f.url)" :href="f.url" target="_blank" rel="noopener noreferrer">{{f.id}}　{{f.publisher}}</a>
              <b v-else>{{f.id}}　{{f.publisher}}</b>　{{f.excerpt}}
            </p>
          </UiFold>
        </section>
        <slot name="rounds"/>
        <UiFold class="reasoning" open>
          <template #title>Agent 决策过程　{{report.trace.length}} 步</template>
          <ol><li v-for="t in report.trace" :key="t">{{t}}</li></ol>
          <p class="muted-text">产品也可能因排除或对比被提及。位次只取以产品开头的明确编号条目，仍需人工判断。</p>
          <p class="muted-text">对照题　{{plan.control}}　只检查候选入选变化。受控回答不能推断公网推荐率，复核结论也需核验。</p>
        </UiFold>
      </template>
    </article>

    <article v-if="report && !plan.draftLabel" class="title-study" :data-threshold="threshold">
      <div class="lineup"><h3>标题对照</h3>
        <label>入选范围　前 <WorkSelect class="field-select" v-model="threshold"><WorkOption v-for="n in [1,3,4,5,10,20]" :key="n" :value="n">{{n}}</WorkOption></WorkSelect> 条</label>
      </div>
      <div class="vs">
        <div v-for="(title,i) in [plan.forumTitle,plan.candidateTitle]" :key="i" class="tinted title-arm" :class="{candidate:i}">
          <b>{{i?'Agent 候选标题':'原始对照标题'}}</b><p>{{title}}</p>
          <template v-for="(v,j) in [report.titles,report.full]" :key="j">
            <p v-if="v">{{j?'固定正文':'仅标题'}}　第 {{i?v.after:v.before}} / {{v.size}} 名　
              <span class="title-status">{{(i?v.after:v.before)<=threshold?'入选':'未入选'}}</span></p>
          </template>
        </div>
      </div>
      <p class="muted-text">仅标题使用明确引用的网址，固定正文使用同一版正文与冻结的网页摘录。此处只切换显示阈值，主实验始终取前 {{plan.k}} 条。</p>
      <UiFold v-if="report.titles">
        <template #title>最相关的网页标题</template>
        <ol><li v-for="p in report.titles.nearest" :key="p.url"><a v-if="web(p.url)" :href="p.url" target="_blank" rel="noopener noreferrer">{{p.title}}</a><span v-else>{{p.title}}</span></li></ol>
      </UiFold>
    </article>
  </div>
</template>
<style scoped src="./strategy-result.css"></style>
