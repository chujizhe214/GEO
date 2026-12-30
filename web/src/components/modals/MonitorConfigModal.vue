<script setup>
import Icon from '@/components/Icon.vue'
import { confirmAction } from '@/lib/confirm'
import { apiCall } from '@/api'
import { ref } from 'vue'
import { canOperate, saveQuestions, state } from '@/store'
import { closeModal, toast } from '@/ui'
import ModalShell from '../ModalShell.vue'

const values = ref((state.questions || []).map(question => question.text).join('\n'))
const busy = ref(false)

async function generate() {
  if (!await confirmAction('生成候选问题', '将品牌名、行业发给 DeepSeek 生成候选问题。会产生一次 API 调用费用，保存前可修改。', '确认生成')) return
  busy.value = true
  try {
    const rows = await apiCall('/api/topics', { method: 'POST', body: JSON.stringify({ brandId: state.brand.id, confirmed: true }) })
    values.value = [...new Set([...values.value.split('\n'), ...rows])].filter(Boolean).join('\n')
  } catch (error) { toast(error.message, 'error') }
  finally { busy.value = false }
}

async function save() {
  if (!canOperate()) return
  const texts = values.value.split('\n').map(line => line.trim()).filter(Boolean)
  if (!texts.length) { toast('至少填写一条问题', 'error'); return }
  busy.value = true
  try {
    await saveQuestions(texts)
    closeModal()
  } catch (error) {
    toast(error.message, 'error')
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <ModalShell title="配置监测问题" subtitle="保留的提问沿用原有监测结果，新问题显示为待采集。">
    <label class="form-label" for="monitor-questions">监测问题集（每行一条，最多 100 条）</label>
    <UiField multiline id="monitor-questions" v-model="values" class="textarea" rows="9"/>
    <UiAction type="button" class="button soft" :disabled="busy" @click="generate">
      <Icon name="agent"/>AI 补充候选问题
    </UiAction>
    <template #footer>
      <UiAction class="button" type="button" @click="closeModal">取消</UiAction>
      <UiAction class="button primary" type="button" :disabled="busy" @click="save">保存问题</UiAction>
    </template>
  </ModalShell>
</template>
<style scoped>
#monitor-questions {margin-bottom:14px}
</style>
