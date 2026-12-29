<script setup>
import { computed, ref, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { apiCall } from '@/api'
import { state, canOperate } from '@/store'
import { displayTime } from '@/lib/format'
import PageHeading from '@/components/PageHeading.vue'

const route = useRoute(), router = useRouter()
const data = ref({ pages: [], questions: [], runs: [], sources: 0 })
const page = ref(Number(route.query.page) || 0)
const question = ref(Number(route.query.question) || 0)
const k = ref(4)
const busy = ref(false), error = ref(''), selected = ref(0)
const current = computed(() => data.value.runs.find(r => r.id === selected.value))
const result = computed(() => current.value && JSON.parse(current.value.snapshot))
const arms = computed(() => result.value ? [result.value.before, result.value.after] : [])
const brandId = state.brand.id
const safe = url => /^https?:\/\/|^\/read\/\d+$/.test(url)
const source = kind => ({ CITED: '联网标注摘要', SEARCH_RESULT: '搜索候选摘要', LOCAL: '本地文章' }[kind])
const formatRank = arm => !arm.mentioned ? '未提及' : arm.rank ? '推荐第 ' + arm.rank + ' 位' : '已提及 · 无明确位次'

async function load() {
  error.value = ''
  try {
    data.value = await apiCall('/api/lab?brandId=' + brandId)
    const last = data.value.runs.find(r => r.id === Number(route.query.run))
      || data.value.runs.find(r => !page.value || r.publicationId === page.value)
    page.value ||= last?.publicationId || data.value.pages[0]?.id
    question.value ||= last?.questionId || data.value.questions[0]?.id
    selected.value = last?.id
    if (last) k.value = JSON.parse(last.snapshot).topK
  } catch (e) { error.value = e.message }
}
onMounted(load)

async function compare() {
  if (!confirm('将把同一问题及两组检索片段交给 DeepSeek，最多产生 2 次付费调用。继续实验？')) return
  busy.value = true
  error.value = ''
  try {
    const run = await apiCall('/api/lab', { method: 'POST', body: JSON.stringify({
      brandId, publicationId: page.value, questionId: question.value, topK: k.value
    }) })
    data.value.runs.unshift(run)
    selected.value = run.id
  } catch (e) { error.value = e.message }
  finally { busy.value = false }
}
</script>
<template>
  <PageHeading title="检索对照实验" desc="固定问题、模型与检索规则，比较加入目标文章前后的回答。">
    <button v-if="data.runs.length" class="button" @click="router.push('/agent?review=1')">交给 Agent 复盘</button>
  </PageHeading>
  <div class="research">
    <section class="paper setup">
      <div class="lineup">
        <h3>实验条件</h3>
        <small>{{ data.sources }} 条联网摘要 · <a href="/read" target="_blank" rel="noopener">本机文章 {{ data.pages.length }} 篇 ↗</a></small>
      </div>
      <div v-if="!data.pages.length" class="notice">
        请先通过稿件审核，再从写作页发布到本机。
        <button class="button small" @click="router.push('/writing')">查看稿件</button>
      </div>
      <div v-else>
        <div class="settings">
          <label>目标文章<select v-model="page" class="input"><option v-for="p in data.pages" :key="p.id" :value="p.id">P{{ p.id }}　{{ p.title }}</option></select></label>
          <label>检索篇数<select v-model="k" class="input"><option v-for="n in 8" :key="n" :value="n">Top {{ n }}</option></select></label>
          <label class="query">监测问题<select v-model="question" class="input"><option v-for="q in data.questions" :value="q.id" :key="q.id">Q{{ q.id }}　{{ q.text }}</option></select></label>
          <button class="button primary" v-if="canOperate()" :disabled="busy || !question" @click="compare">{{ busy ? '计算中…' : '运行对照' }}</button>
          <span v-else>运营可运行实验</span>
        </div>
        <div class="lineup notes">
          <small><a :href="'/read/' + page" target="_blank" rel="noopener">打开原稿 ↗</a>　BGE 检索 · DeepSeek 问答 · 仅用本机语料，结果不计入公网监测</small>
          <button v-if="page && question" class="table-action" @click="router.push({name:'optimization',query:{page,question}})">用这篇文章和问题做多轮优化 →</button>
        </div>
      </div>
      <p v-if="error" role="alert" class="warn">{{ error }}</p>
    </section>
    <section class="paper" v-if="data.runs.length">
      <div class="lineup">
        <h3>历史回放</h3>
        <select class="input picker" v-model="selected" aria-label="实验历史">
          <option v-for="r in data.runs" :key="r.id" :value="r.id">#{{ r.id }}　Q{{ r.questionId }} × P{{ r.publicationId }}　{{ displayTime(r.startedAt) }}</option>
        </select>
      </div>
      <template v-if="result">
        <p class="headline">{{ result.question }}</p>
        <p class="muted-text">{{ result.target }} · {{ result.title }}　/　{{ current.model }}　/　{{ result.embedding }}　/　Top {{ result.topK }}</p>
        <div class="notice" :class="{ good: result.after.citedTarget }">
          <b>{{ result.reused ? '目标文章未进入前 ' + result.topK + ' 条，两组上下文相同，复用同一回答。' : result.after.citedTarget ? '加入文章后，模型在回答中标注了 ' + result.target + '。' : '文章进入了检索结果，回答未标注该文。' }}</b>
          <div><small>单次结果不能证明稳定提升。编号校验仅确认引用指向已提供的资料，内容仍需核对。</small></div>
        </div>
        <div class="arms">
          <section v-for="(arm,i) in arms" :key="i" class="arm" :class="{ treatment: i === 1 }">
            <div class="lineup"><h3><span class="arm-id">{{ i ? 'B' : 'A' }}</span>{{ i ? '加入目标文章' : '排除目标文章' }}</h3><strong>{{ formatRank(arm) }}</strong></div>
            <small>有效引用 {{ arm.cited.join(' · ') || '无' }}</small>
            <p v-if="arm.invalid.length" class="warn">编号无效 {{ arm.invalid.join('、') }}</p>
            <div class="answer">{{ arm.answer.replaceAll('**','') }}</div>
            <h4>片段与余弦相似度</h4>
            <details v-for="{passage: p, score} in arm.hits" :key="p.key">
              <summary><b :class="{ match: p.key === result.target }">{{ p.key }}　{{ score.toFixed(3) }}</b>　{{ p.title || source(p.kind) }}</summary>
              <p>{{ p.text }}</p>
              <a v-if="safe(p.url)" :href="p.url" target="_blank" rel="noreferrer">{{ source(p.kind) }} ↗</a>
            </details>
          </section>
        </div>
        <details><summary>实验参数与提示词</summary><p>温度 0　/　匹配别名 {{ result.aliases.join('、') }}</p>
          <p class="answer">{{ result.instruction }}</p><p>B 组候选按相似度排序，A 组仅排除 {{ result.target }}。{{ result.corpus.join(' · ') }}</p>
        </details>
      </template>
    </section>
  </div>
</template>
<style src="./research.css"></style>
<style scoped>
.settings {display:grid;grid-template-columns:minmax(0,1fr) 132px;gap:12px;align-items:end;margin-top:15px}
label {color:var(--muted);font-size:13px;min-width:0}
select.input {display:block;width:100%;max-width:100%;margin-top:6px;text-overflow:ellipsis}
select.picker {width:min(100%,340px)}
.notes {margin-top:14px}
.headline {font-size:17px;font-weight:600;line-height:1.55;margin:15px 0 4px}
.arms{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:16px;margin:18px 0 14px}
.arm{border:1px solid var(--line);border-radius:var(--radius);padding:16px;min-width:0}
.arm h3{display:flex;align-items:center;gap:9px;font-size:15px;font-weight:600}
.arm-id{display:inline-grid;place-items:center;width:24px;height:24px;font-size:13px;font-weight:600;border-radius:var(--radius-sm);background:var(--surface-soft)}
.arm.treatment .arm-id{background:var(--ink);color:var(--surface)}
.arm strong{font-size:13px;font-weight:500}
.arm>small{display:block;margin-top:9px}
.arm .answer{margin:12px 0 18px;line-height:1.85}
.match{color:var(--ink);background:var(--primary-soft);border-radius:4px;padding:2px 5px}
@media(max-width:1000px){.arms{grid-template-columns:minmax(0,1fr)}}
@media(max-width:640px){.settings{grid-template-columns:minmax(0,1fr)}.arm{padding:13px}.headline{font-size:16px}}
</style>
