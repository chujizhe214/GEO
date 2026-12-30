import { ref, watch } from 'vue'

const preference = 'geo:workspace-theme'
export const followSystem = ref(localStorage.getItem(preference) === 'system')
watch(followSystem, enabled => localStorage.setItem(preference, enabled ? 'system' : 'white'))
