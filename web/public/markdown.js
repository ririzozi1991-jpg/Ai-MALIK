function escapeHtml(str) {
  return String(str || '')
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;');
}

export function renderSafeMarkdown(rawText) {
  if (!rawText) return '';
  const codeBlocks = [];
  let text = String(rawText).replace(/```([a-zA-Z0-9_-]*)\n([\s\S]*?)```/g, (_, lang, code) => {
    const idx = codeBlocks.length;
    codeBlocks.push(
      `<pre data-lang="${escapeHtml(lang || 'code')}"><code>${escapeHtml(code.trimEnd())}</code></pre>`
    );
    return `\n@@CODE_BLOCK_${idx}@@\n`;
  });

  const lines = text.split('\n');
  const html = [];
  let inList = false;
  let inTable = false;

  const closeList = () => {
    if (inList) {
      html.push('</ul>');
      inList = false;
    }
  };
  const closeTable = () => {
    if (inTable) {
      html.push('</tbody></table>');
      inTable = false;
    }
  };

  const inlineFormat = (line) =>
    escapeHtml(line)
      .replace(/`([^`]+)`/g, '<code>$1</code>')
      .replace(/\*\*([^*]+)\*\*/g, '<strong>$1</strong>')
      .replace(/\*([^*]+)\*/g, '<em>$1</em>');

  for (let i = 0; i < lines.length; i++) {
    const rawLine = lines[i];
    const line = rawLine.trim();

    if (/^@@CODE_BLOCK_(\d+)@@$/.test(line)) {
      closeList();
      closeTable();
      const idx = Number(line.match(/^@@CODE_BLOCK_(\d+)@@$/)[1]);
      html.push(codeBlocks[idx]);
      continue;
    }

    if (line.startsWith('|') && line.endsWith('|')) {
      closeList();
      const cells = line
        .slice(1, -1)
        .split('|')
        .map((c) => c.trim());
      if (cells.every((c) => /^:?-{2,}:?$/.test(c))) continue;
      if (!inTable) {
        inTable = true;
        html.push('<table><thead><tr>');
        cells.forEach((c) => html.push(`<th>${inlineFormat(c)}</th>`));
        html.push('</tr></thead><tbody>');
      } else {
        html.push('<tr>');
        cells.forEach((c) => html.push(`<td>${inlineFormat(c)}</td>`));
        html.push('</tr>');
      }
      continue;
    }
    closeTable();

    if (line.startsWith('### ')) {
      closeList();
      html.push(`<h4>${inlineFormat(line.slice(4))}</h4>`);
    } else if (line.startsWith('## ')) {
      closeList();
      html.push(`<h3>${inlineFormat(line.slice(3))}</h3>`);
    } else if (line.startsWith('# ')) {
      closeList();
      html.push(`<h2>${inlineFormat(line.slice(2))}</h2>`);
    } else if (line.startsWith('- ') || line.startsWith('* ')) {
      if (!inList) {
        inList = true;
        html.push('<ul>');
      }
      html.push(`<li>${inlineFormat(line.slice(2))}</li>`);
    } else if (!line) {
      closeList();
    } else {
      closeList();
      html.push(`<p>${inlineFormat(rawLine)}</p>`);
    }
  }
  closeList();
  closeTable();
  return html.join('\n');
}
