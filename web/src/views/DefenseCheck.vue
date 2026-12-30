<script setup>
import { ref, watch, computed } from 'vue'
import { apiCall } from '@/api'
import { state, canOperate } from '@/store'
import { displayTime } from '@/lib/format'
import Icon from '@/components/Icon.vue'

const props = defineProps(['home','busy','current'])
const checking = defineModel('checking', {default:false})
const selected = ref(0)
const version = computed(() => props.home.plans.find(p=>p.id === selected.value))
const proof = ref(null), failure = ref('')
const hold = computed(() => props.home.history.find(h=>h.action==='HOLD' && h.learning && h.planId===selected.value))
watch(() => props.home.plans, list => {
  if (!list.some(p=>p.id===selected.value)) {
    const prior = props.home.history.find(h=>h.action==='HOLD' && h.learning && list.some(p=>p.id===h.planId))
    selected.value = prior?.planId || props.current.id
  }
}, {immediate:true})
watch(() => version.value?.digest, () => { proof.value=null; failure.value='' })

async function check() {
  if (checking.value || props.busy || !canOperate() || !version.value) return
  checking.value=true
  failure.value=''
  proof.value=null
  const {id:planId, digest} = version.value
  try {
    const data = await apiCall('/api/strategy/agent/safeguard', {
      method:'POST', body:JSON.stringify({brandId:state.brand.id, planId, digest})
    })
    if (data.digest===version.value?.digest && data.planId===selected.value) proof.value=data
    else failure.value='资料版本已变化，请重新检查。'
  } catch(e) { failure.value=e.message }
  finally { checking.value=false }
}
</script>

<template>
  <section class="def-block" aria-label="回退检查">
    <div class="def-line">
      <div>
        <p class="def-meta">05　{{state.brand.name}} · 隔离副本　/　本机 BGE　/　不调用云端模型</p>
        <h1>不相关的问题，会被影响吗？</h1>
      </div>
      <WorkSelect v-model="selected" class="def-picker" :disabled="checking || busy" aria-label="回退测试资料">
        <WorkOption v-for="p in home.plans" :key="p.id" :value="p.id">{{p.vehicle}} · 改写 #{{p.study}}</WorkOption>
      </WorkSelect>
    </div>
    <p class="def-intro">临时替换一份资料，用冻结的无关问题重查。如果原本落选的文档进入前 {{version?.k}}，Agent 会恢复原文并再次检索。</p>
    <div class="def-panel">
      <div class="def-line">
        <h2>{{version?.vehicle}}　·　{{proof?'改写 V'+proof.version:'改写候选'}}</h2>
        <UiAction v-if="canOperate()" variant="filled" class="def-primary" :disabled="busy || checking" @click="check">
          {{checking?'正在检索与复查…':proof?'重新检查':'运行回退检查'}} <Icon name="refresh"/>
        </UiAction>
      </div>
      <p v-if="!canOperate()">本机检查需要运营账号。</p>
      <p v-if="failure" class="def-error" role="alert">{{failure}}</p>
      <template v-if="proof">
        <p class="def-question">{{proof.question}}</p>
        <div class="def-grid guard-chain" aria-label="三次实测">
          <section v-for="(field,i) in ['before','candidate','verified']" :key="field">
            <span>{{['原始资料','试用候选',proof.rolledBack?'回退后复查':'保留候选复查'][i]}}</span>
            <strong :class="{'def-risk':i===1 && proof.rolledBack}">第 {{proof[field].position}} 位</strong>
            <p>{{proof[field].targetTitle}}</p>
            <div class="def-keys">
              <code v-for="key in proof[field].keys" :key="key" :class="{'def-risk':!proof.before.keys.includes(key)}">{{key}}</code>
            </div>
          </section>
        </div>
        <div class="def-verdict" role="status">
          <b>{{proof.rolledBack && proof.originalRestored?'已回退，原始资料和结果顺序均已恢复':'未触发回退，复查结果一致'}}</b>
          <p>检索位次指目标资料在对照题中的排序。每列列出实际进入前 {{proof.k}} 的文档编号。</p>
          <small>{{displayTime(proof.checkedAt)}}　·　版本 {{proof.digest.slice(0,12)}}　·　实验副本已释放</small>
        </div>
      </template>
      <p v-else-if="checking" class="def-live" role="status">在同一批资料上依次检查原文、候选和 Agent 处理后的版本。</p>
      <p v-else class="def-question">只在内存副本中试用改写稿。正式知识库、已发布文章和盲测统计均保持不变。</p>
    </div>
    <p v-if="hold" class="def-foot">历史记录 #{{hold.id}} 在启用前拦截了候选。本页单独检查改写稿试用后是否需要回退，本次检查不改变该历史结论。</p>
  </section>
</template>
