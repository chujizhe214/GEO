<script>
import { defineComponent, h, mergeProps, normalizeClass, ref } from 'vue'
import { Primitive } from 'reka-ui'

// Standard actions are Material buttons. Composite controls (cards, menu rows,
// navigation items) supply their own layout and use the same Material state layer.
export default defineComponent({
  name:'UiAction',
  inheritAttrs:false,
  props:{ title:String, variant:String, type:{type:String,default:'button'} },
  setup(props, { attrs, slots, expose }) {
    const action = ref(null)
    expose({ focus(options){ (action.value?.$el ?? action.value)?.focus(options) } })
    return () => {
      const names = normalizeClass(attrs.class).split(' ')
      const kind = props.variant || (names.includes('button')
        ? names.includes('primary') || names.includes('dark') ? 'filled' : names.includes('soft') || names.includes('danger-soft') ? 'filled-tonal' : 'outlined'
        : 'custom')
      const hint = props.title || attrs['data-hint'] || (kind === 'icon' ? attrs['aria-label'] : undefined)
      const common = { ...attrs, type:props.type, ref:action, 'data-hint':hint }
      if (kind === 'custom') {
        return h(Primitive,mergeProps(common, { as:'button', class:'ui-action' }),{
          default:()=>[...(slots.default?.() || []), h('md-ripple',{disabled:attrs.disabled})]
        })
      }
      const tag = kind === 'icon' ? 'md-icon-button' : 'md-'+kind+'-button'
      common.class = ['material-action', ...names.filter(c=>c !== 'button')]
      const label=slots.default?.()
      return h(tag,common,kind==='icon'?label:[h('span',{class:'action-content'},label)])
    }
  }
})
</script>
