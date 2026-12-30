<script setup>
import { ref } from 'vue'
import { reviewArticle } from '@/store'
import { closeModal, toast } from '@/ui'
import ModalShell from '../ModalShell.vue'

const props = defineProps({ doc: { type: Object, required: true } })
const result = ref('approve')
const note = ref('')
const busy = ref(false)

async function submitReview() {
  if (result.value === 'return' && !note.value.trim()) {
    toast('退回时请填写审核意见', 'error')
    return
  }
  busy.value = true
  try {
    await reviewArticle(props.doc, result.value === 'approve', note.value.trim())
    closeModal()
  } catch (error) {
    toast(error.message, 'error')
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <ModalShell title="审核稿件" :subtitle="doc.title">
    <div class="form-group">
      <label class="form-label" for="review-result">审核结果</label>
      <WorkSelect id="review-result" v-model="result">
        <WorkOption value="approve">通过</WorkOption>
        <WorkOption value="return">退回修改</WorkOption>
      </WorkSelect>
    </div>
    <label class="form-label" for="review-note">审核意见（退回时必填）</label>
    <UiField multiline id="review-note" v-model="note" class="textarea" maxlength="500" rows="4" />
    <template #footer>
      <UiAction class="button" type="button" @click="closeModal">取消</UiAction>
      <UiAction class="button primary" type="button" :disabled="busy" @click="submitReview">确认审核结果</UiAction>
    </template>
  </ModalShell>
</template>
