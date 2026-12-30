<script setup>
import {computed} from 'vue'
import {useRoute} from 'vue-router'
import {state} from '@/store'
import Icon from './Icon.vue'

defineEmits(['navigate'])
const props=defineProps({
  title:{type:String,required:true}, hint:String, action:String, to:[String,Object],
  icon:{type:String,default:'book'}, steps:Array,current:{type:Number,default:0}
})
const route=useRoute()
const context=computed(()=>{
  const intro={
    defense:['答辩准备','演示流程',['确认当前问题、样本和改写依据','演示决策过程与知识改动','用新题验证效果并检查回退机制']],
    writing:['稿件工作台','协作流程',['整理来源并提交稿件','核实事实及引用依据','发布到本机或选择外部渠道']]
  }
  const [label, heading, details] = intro[route.name] || [state.brand?.name]
  return {label, heading, details}
})
const stepList=computed(()=>props.steps || [])
function follow() {
  if (props.to==='/writing') state.writingTab='稿件工作台'
}
</script>

<template>
  <div class="guide" :class="{'with-steps':stepList.length}">
    <section class="guide-brief">
      <div class="guide-copy">
        <span v-if="stepList.length" class="guide-label"><Icon :name="icon" :size="17"/>{{context.label}}</span>
        <h2>{{title}}</h2>
        <p>{{hint}}</p>
      </div>
      <div v-if="to || $slots.default" class="guide-actions">
        <slot/>
        <RouterLink v-if="to" class="button primary" :to="to" @click="follow();$emit('navigate')">{{action}}<Icon name="arrow"/></RouterLink>
      </div>
    </section>
    <aside v-if="stepList.length" class="guide-context">
      <h3>{{context.heading}}</h3>
      <ol>
        <li v-for="(item,i) in stepList" :key="item" :class="{complete:i<current}" :aria-current="i===current?'step':undefined">
          <span><Icon v-if="i<current" name="check" :size="17"/><template v-else>{{ i+1 }}</template></span>
          <div><b>{{item}}</b><p v-if="context.details">{{context.details[i]}}</p></div>
        </li>
      </ol>
    </aside>
  </div>
</template>

<style scoped>
.guide{display:grid;min-width:0;grid-template-columns:minmax(0,1fr);padding:var(--panel-pad,28px);
  background:var(--surface);border-radius:var(--radius);border:1px solid var(--border)}
.guide.with-steps{grid-template-columns:minmax(0,1.3fr) minmax(320px,1fr);gap:clamp(24px,4cqw,54px)}
.guide-brief{display:flex;align-items:center;justify-content:space-between;gap:20px;min-width:0}
.with-steps .guide-brief{flex-direction:column;justify-content:center;align-items:flex-start}
.guide-label{display:flex;align-items:center;gap:8px;color:var(--muted);font-weight:500;font-size:14px;margin-bottom:12px}
.guide-brief h2{font-size:18px;line-height:1.45;letter-spacing:0;margin:0 0 6px;font-weight:600}
.guide-brief p{margin:0;color:var(--muted);font-size:14px;line-height:1.8;max-width:42em}
.guide-actions{display:flex;align-items:center;flex-wrap:wrap;gap:10px;flex-shrink:0;max-width:100%}
.guide .guide-actions a.button{padding-inline:16px}
.guide-context{min-width:0;padding-left:clamp(24px,3cqw,40px);border-left:1px solid var(--line)}
.guide-context h3{font-weight:600;font-size:16px;line-height:1.55;margin:0 0 16px}
.guide-context ol{list-style:none;padding:0;margin:0}
.guide-context li{display:flex;gap:15px;position:relative;padding-bottom:22px;line-height:1.5}
.guide-context li:last-child{padding-bottom:0}
.guide-context li:not(:last-child):before{content:"";width:1px;position:absolute;left:13px;top:32px;bottom:6px;background:var(--line)}
.guide-context li>span{display:grid;place-items:center;width:26px;height:26px;border-radius:var(--radius-sm);font:600 14px var(--numbers);flex:none;background:var(--surface-soft);color:var(--muted)}
.guide-context li[aria-current]>span{color:white;background:var(--accent-fill)}
.guide-context li.complete>span{color:var(--teal);background:var(--teal-soft)}
.guide-context b{font-size:15px;font-weight:610}
.guide-context p{margin:4px 0 0;color:var(--muted);font-size:13px}
@container work (max-width:850px){
 .guide.with-steps{grid-template-columns:minmax(0,1fr)}
 .guide-context{border-left:none;border-top:1px solid var(--line);padding:20px 0 0}
}
@container work (max-width:620px){
 .guide-brief{align-items:flex-start;flex-direction:column;gap:16px}
 .guide-brief h2{font-size:16px}
 .guide-brief p{font-size:14px;line-height:1.7}
}
@media(max-width:900px){.guide .guide-actions a.button{min-height:44px}}
</style>
