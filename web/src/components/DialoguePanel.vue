<script setup>
import { ref, computed, nextTick, watch } from 'vue'
import Icon from './Icon.vue'
const props=defineProps({
  trace:{type:Object,required:true},pending:Boolean,busy:Boolean,editable:Boolean,
  expanded:Boolean,before:String,after:String,decided:Boolean
})
const emit=defineEmits(['reply'])
const draft=ref(''),field=ref(null)
const turns=computed(()=>props.trace.turns)
const answers=computed(()=>turns.value.filter(t=>t.reply).length)
const firstNeeds=computed(()=>props.trace.beforeNeeds?.intent?.items || [])
watch(()=>props.trace.token,async token=>{
  draft.value=''
  if(token && props.editable){
    await nextTick()
    field.value?.focus({preventScroll:true})
    field.value?.scrollIntoView({block:'nearest'})
  }
},{immediate:true})
function send(skip){
  if(!props.pending||props.busy||!props.editable||(!skip&&!draft.value.trim()))return
  emit('reply',{skip,text:skip?'':draft.value.trim()})
}
</script>

<template>
  <section class="interview" aria-label="Agent 需求访谈">
    <UiFold :locked="pending" v-if="turns.length" :open="pending||expanded">
      <template #title><span v-if="!pending">需求对话 · {{turns.length}} 轮　<span>补充 {{answers}} 次{{trace.skipped?'，已跳过其余追问':''}}</span></span>
      <span v-else class="waiting">正在澄清需求 · 第 {{turns.length}} 轮</span></template>
      <div v-for="(turn,i) in turns" :key="turn.askedAt" class="exchange">
        <div class="agent">
          <div class="avatar" aria-hidden="true"><Icon name="agent"/></div>
          <div>
            <b>知域 Agent <small>　{{String(i+1).padStart(2,'0')}} / 02</small></b>
            <p class="prompt">{{turn.question}}</p>
            <small>根据「{{turn.anchor}}」　{{turn.reason}}</small>
          </div>
        </div>
        <p v-if="turn.answeredAt" class="user">{{turn.reply || '跳过剩余追问，按现有信息继续。'}}</p>
      </div>
    </UiFold>
    <UiForm v-if="pending && editable" @submit.prevent="send(false)" class="reply">
      <label for="agent-clarify">补充你的实际需求</label>
      <UiField multiline id="agent-clarify" ref="field" maxlength="200" rows="2" v-model="draft" :disabled="busy"
        placeholder="用一句话说明你的要求，无需提供品牌、型号或个人信息。"
        @keydown.ctrl.enter.prevent="!$event.isComposing && send(false)"></UiField>
      <div class="actions">
        <small>已保存进度 · {{draft.length}} / 200</small>
        <UiAction type="button" class="def-quiet" :disabled="busy" @click="send(true)">跳过剩余追问</UiAction>
        <UiAction variant="filled" class="def-primary" type="submit" :disabled="busy||!draft.trim()">提交回答 <Icon name="arrow"/></UiAction>
      </div>
    </UiForm>
    <p v-else-if="pending" class="muted">请使用有操作权限的账号回答。</p>
    <p v-if="trace.stop" class="stop">{{trace.stop}}</p>
    <UiFold v-if="trace.beforeRoute" class="decision">
      <template #title>原选型与调整　{{before||'暂不推荐'}} → {{decided?(after||'暂不推荐'):'重新检索中'}}</template>
      <p>首问判断　{{trace.beforeRoute.why}}</p>
      <p v-for="n in firstNeeds" :key="n.id"><b>{{n.kind==='OR'?'替代':n.required?'必要':'偏好'}}</b>　{{n.label}} <small>「{{n.quote}}」</small></p>
      <p v-if="trace.beforeReview?.query">首问检索　{{trace.beforeReview.query}}</p>
      <p v-if="trace.beforeReview">原选型有 {{trace.beforeReview.pairs.length}} 对外部证据通过交叉核查。</p>
      <p v-if="trace.effective" class="transcript">两组最终回答依据的完整问题<br>{{trace.effective}}</p>
      <small v-if="trace.fingerprint">对话与决策指纹　{{trace.fingerprint}}</small>
    </UiFold>
  </section>
</template>

<style scoped>
.interview{margin:22px 0;overflow-wrap:anywhere;line-height:1.65}
.interview .fold-panel{border-top:1px solid var(--line);padding:12px 0}
.interview .fold-title{color:var(--primary);cursor:pointer;font-size:.95rem}
.interview .fold-title.waiting{display:block;color:var(--muted);cursor:default}
.interview small,.muted,.interview .fold-title span{color:var(--muted);font-size:.87rem}
.agent{display:flex;align-items:flex-start;gap:14px;margin-top:16px;max-width:55em}
.avatar{display:grid;place-items:center;width:34px;height:34px;flex:none;border-radius:50%;background:var(--primary);color:white}
.agent b{font-size:.95rem}
.prompt{font-size:clamp(1.05rem,1.7vw,1.24rem);margin:.3em 0}
.user{margin:20px 0 10px auto;width:fit-content;max-width:85%;border-radius:18px 18px 4px 18px;background:var(--surface-soft);padding:13px 18px;white-space:pre-wrap}
.reply{border:1px solid var(--line);padding:18px 22px;border-radius:20px;background:var(--surface);margin-top:12px}
.reply:focus-within{border-color:var(--primary)}
.reply label{font-weight:600;font-size:.95rem}
.reply textarea{display:block;background:transparent;width:100%;max-width:100%;resize:vertical;outline:0;box-shadow:none;border:0;padding:10px 0;font:inherit;color:var(--ink);min-height:86px}
.actions{display:flex;gap:12px;flex-wrap:wrap;align-items:center}
.actions small{margin-right:auto}
.stop{margin:5px 0 15px;color:var(--muted);font-size:.92rem}
.decision p{font-size:.94rem;margin:8px 0}
.transcript{white-space:pre-line;background:var(--surface-soft);padding:12px 16px;border-radius:12px}
@media(max-width:580px){.actions small{width:100%}.actions{gap:8px;justify-content:space-between}.reply{padding:14px}.agent{gap:9px}.actions button{font-size:.88rem;padding:10px}.user{max-width:96%}}
</style>
