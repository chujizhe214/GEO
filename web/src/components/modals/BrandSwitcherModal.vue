<script setup>
import { useRoute, useRouter } from 'vue-router'
import BrandLogo from '@/components/BrandLogo.vue'
import { closeModal, openModal } from '@/ui'
import { canOperate, openBrand, state } from '@/store'
import ModalShell from '../ModalShell.vue'
import Icon from '../Icon.vue'
import AddWorkspaceModal from './AddWorkspaceModal.vue'

const router = useRouter()
const route = useRoute()
async function choose(brand) {
  if (brand.id === state.brand?.id) { closeModal(); return }
  try {
    // Experiment IDs, selected documents and task links all belong to one brand.
    if (['autopilot','site','agent','writing'].includes(route.name)) {
      await router.replace({name:route.name, query:{brand:brand.name, mode:route.query.mode}})
    } else {
      if (Object.keys(route.query).length) await router.replace({name:route.name})
      await openBrand(brand)
    }
    closeModal()
  } catch (error) {
    /* 失败提示由 api 层统一 toast */
    console.error(error)
  }
}
</script>

<template>
  <ModalShell title="切换品牌工作台">
    <div class="brand-options">
      <UiAction v-for="brand in state.brands" :key="brand.id" class="brand-option"
              :class="{ active: brand.name === state.brand?.name }" type="button" @click="choose(brand)">
        <BrandLogo :brand="brand"/>
        <span><strong>{{ brand.name }}</strong><small>{{ brand.industry }} · 独立工作台</small></span>
        <Icon :name="brand.name === state.brand?.name ? 'check' : 'chevron'" />
      </UiAction>
    </div>
    <template v-if="canOperate()" #footer>
      <UiAction class="button" type="button" @click="openModal(AddWorkspaceModal)">
        <Icon name="plus" />添加品牌工作台
      </UiAction>
    </template>
  </ModalShell>
</template>
