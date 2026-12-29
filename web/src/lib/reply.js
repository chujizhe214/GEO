import MarkdownIt from 'markdown-it'

// Reply content comes from the model or external sources. Render text and
// Markdown only, never raw HTML, external images or non-web URLs.
const md = new MarkdownIt({ html:false, breaks:true, linkify:false })
md.disable('image')
md.validateLink = url => /^https?:\/\//i.test(url)
md.renderer.rules.link_open = (tokens, index, options, env, renderer) => {
  tokens[index].attrSet('target', '_blank')
  tokens[index].attrSet('rel', 'noopener noreferrer')
  return renderer.renderToken(tokens, index, options)
}

export function replyContent(text) {
  const template = document.createElement('template')
  template.innerHTML = md.render(text || '')
  return template.content
}

// Walk the finished markup once. Append a block only when its first text
// arrives, so list markers, table rows and unclosed Markdown never flash.
export function* revealText(source, target) {
  for (const child of source.childNodes) {
    if (child.nodeType === Node.TEXT_NODE) {
      const node = target.appendChild(document.createTextNode(''))
      if (!child.data.trim()) node.data = child.data
      else yield {node, text:child.data}
    } else if (child.nodeType === Node.ELEMENT_NODE) {
      yield* revealText(child, target.appendChild(child.cloneNode(false)))
    }
  }
}
