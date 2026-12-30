// Register only the Material Web elements used in the workspace.
import '@material/web/button/filled-button.js'
import '@material/web/button/filled-tonal-button.js'
import '@material/web/button/outlined-button.js'
import '@material/web/button/text-button.js'
import '@material/web/iconbutton/icon-button.js'
import '@material/web/checkbox/checkbox.js'
import '@material/web/switch/switch.js'
import '@material/web/textfield/outlined-text-field.js'
import '@material/web/tabs/tabs.js'
import '@material/web/tabs/primary-tab.js'
import '@material/web/tabs/secondary-tab.js'
import '@material/web/ripple/ripple.js'
import '@material/web/focus/md-focus-ring.js'
import '@material/web/progress/linear-progress.js'
import { defineComponent, h } from 'vue'
import { Primitive } from 'reka-ui'
import UiAction from './UiAction.vue'
import UiField from './UiField.vue'
import UiChoice from './UiChoice.vue'
import UiFold from './UiFold.vue'
import WorkSelect from '@/components/WorkSelect.vue'
import WorkspaceGuide from '@/components/WorkspaceGuide.vue'

const UiForm = defineComponent({
  setup(_, { slots }) {
    return () => h(Primitive, { as:'form', novalidate:true }, slots)
  }
})
// Semantic rows and cells keep their header associations when the grid scrolls.
const UiTable = defineComponent({
  setup(_, { slots }) {
    return () => h(Primitive, { as:'table', class:'ui-data-table' }, slots)
  }
})
const WorkOption = defineComponent({
  name:'WorkOption',
  props:{ value:[String,Number], label:String, disabled:Boolean },
  setup: () => () => null
})
export default function install(app) {
  const components = {UiAction, UiField, UiChoice, UiFold, UiForm, UiTable, WorkSelect, WorkOption, WorkspaceGuide}
  for (const [name, component] of Object.entries(components)) app.component(name,component)
}
