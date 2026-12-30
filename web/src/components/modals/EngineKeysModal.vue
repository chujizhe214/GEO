<script setup>
import { onMounted, reactive, ref } from 'vue'
import { apiCall } from '@/api'
import { refreshOverview, state } from '@/store'
import { closeModal, toast } from '@/ui'
import ModalShell from '../ModalShell.vue'

const engines = ref([])
const keys = reactive({})
const loading = ref(true)

async function load() {
  loading.value = true
  try {
    engines.value = await apiCall('/api/engines')
  } catch (error) {
    toast(error.message, 'error')
  } finally {
    loading.value = false
  }
}

async function save(engine) {
  const value = String(keys[engine.id] || '').trim()
  keys[engine.id] = ''
  if (!value) { toast('请先粘贴密钥', 'error'); return }
  if (value.length < 16) { toast('密钥长度不对，请确认复制完整', 'error'); return }
  try {
    const saved = await apiCall(`/api/engines/${engine.id}/key`, {
      method: 'POST',
      body: JSON.stringify({ apiKey: value })
    })
    toast(`已保存，掩码 ${saved.masked}`)
    await load()
    await refreshOverview(true)
  } catch (error) {
    toast(error.message, 'error')
  }
}

async function verify(engine) {
  try {
    toast('正在用当前密钥发一次最小请求…')
    const result = await apiCall(`/api/engines/${engine.id}/verify`, { method: 'POST' })
    if (result.ok) toast(`连通正常：${result.latencyMs}ms，模型回复「${result.reply || ''}」`)
    else toast(`连通失败：${result.error || '未知错误'}`, 'error')
  } catch (error) {
    toast(error.message, 'error')
  }
}

async function clear(engine) {
  try {
    await apiCall(`/api/engines/${engine.id}/key`, { method: 'DELETE' })
    toast('已清除本机保存的密钥')
    await load()
  } catch (error) {
    toast(error.message, 'error')
  }
}

onMounted(() => {
  if (state.demo) { loading.value = false; return }
  load()
})
</script>

<template>
  <ModalShell title="引擎接入配置" wide
              subtitle="密钥只写入本机文件：不入库、不进仓库、不进日志。保存后输入框立即清空，接口只回传掩码。">
    <p v-if="state.demo" class="form-help" style="line-height:1.9">
      离线界面演示没有后端，无法保存密钥。用后端地址登录后可在这里接入 DeepSeek、通义千问等引擎。
    </p>
    <p v-else-if="loading" class="form-help">正在读取引擎列表…</p>
    <template v-else>
      <div v-for="engine in engines" :key="engine.id" class="engine-setup">
        <div class="engine-info">
          <div>
            <strong>{{ engine.name }}</strong>
            <small class="form-help" style="display:block">
              {{ engine.model || '未指定模型' }} · {{ engine.search ? '支持联网检索，可返回引用源' : '不返回引用源' }}
              · 来源 {{ engine.keySource === 'local' ? '本机密钥文件' : engine.keySource === 'config' ? '环境变量' : '—' }}
            </small>
          </div>
          <div>
            <span v-if="engine.configured" class="status-pill success">已接入 {{ engine.masked || '' }}</span>
            <span v-else class="status-pill neutral">未配置</span>
          </div>
        </div>
        <div class="engine-controls">
          <UiField v-model="keys[engine.id]" class="input" type="password"
                 :placeholder="engine.configured ? '替换为新密钥' : '粘贴 API Key'"
                 autocomplete="new-password" :aria-label="engine.name+' API 密钥'" spellcheck="false"/>
          <UiAction class="button small primary" type="button" @click="save(engine)">保存</UiAction>
          <UiAction v-if="engine.configured" class="button small" type="button" @click="verify(engine)">测试连通</UiAction>
          <UiAction v-if="engine.keySource === 'local'" class="button small danger-soft" type="button" @click="clear(engine)">清除</UiAction>
        </div>
      </div>
      <p class="form-help" style="margin-top:14px">
        DeepSeek 联网需单独选择。明确标注、搜索候选和正文链接分开统计。本机 Ollama 在多模型监测页自动检测。
      </p>
    </template>
    <template #footer>
      <UiAction class="button" type="button" @click="closeModal">关闭</UiAction>
    </template>
  </ModalShell>
</template>
<style scoped>
.engine-setup{padding:20px 0;border-bottom:1px solid var(--line)}
.engine-setup:first-child{padding-top:0}
.engine-info,.engine-controls{display:flex;gap:10px;align-items:center;flex-wrap:wrap}
.engine-info{justify-content:space-between}
.engine-info strong{font-size:16px;color:var(--ink);font-weight:620}
.engine-info small{margin:4px 0 0;line-height:1.6}
.engine-controls{margin-top:12px}
.engine-controls .ui-field{flex:1 1 196px;min-width:0}
@media(max-width:600px){
  .engine-info{align-items:flex-start}
  .engine-controls{gap:8px}
  .engine-controls .ui-field{flex-basis:100%;width:100%}
}
</style>
