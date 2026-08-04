import { Fragment } from 'react';

/**
 * 简易 Markdown 渲染：代码块 + 行内代码 + 粗体。
 * 不引入第三方库，用正则分段渲染。
 */
export default function MarkdownText({ text }: { text: string }) {
  if (!text) return null;

  // 分割：``` 代码块 或 ` 行内代码 或 **粗体**
  const parts = parseBlocks(text);

  return (
    <>
      {parts.map((part, i) => {
        if (part.type === 'code-block') {
          return (
            <pre key={i} className="md-code-block">
              <code className={part.lang ? `language-${part.lang}` : ''}>
                {part.content}
              </code>
            </pre>
          );
        }
        if (part.type === 'code-inline') {
          return <code key={i} className="md-code-inline">{part.content}</code>;
        }
        if (part.type === 'bold') {
          return <strong key={i}>{part.content}</strong>;
        }
        return <Fragment key={i}>{part.content}</Fragment>;
      })}
    </>
  );
}

type Part = { type: 'text' | 'code-block' | 'code-inline' | 'bold'; content: string; lang?: string };

function parseBlocks(text: string): Part[] {
  const parts: Part[] = [];
  let remaining = text;

  // 1. 代码块 ```...```
  while (remaining.length > 0) {
    const fenceIdx = remaining.indexOf('```');
    if (fenceIdx === -1) break;

    // 前面的普通文本
    if (fenceIdx > 0) {
      const before = remaining.slice(0, fenceIdx);
      parts.push(...parseInline(before));
    }
    remaining = remaining.slice(fenceIdx + 3);

    // 语言标签（可选）
    const langEnd = remaining.indexOf('\n');
    let lang = '';
    let afterLang: string;
    if (langEnd === -1) {
      // 没有换行，整个剩余作为代码
      lang = remaining.trim();
      parts.push({ type: 'code-block', content: '', lang: lang || undefined });
      remaining = '';
      break;
    }
    lang = remaining.slice(0, langEnd).trim();
    afterLang = remaining.slice(langEnd + 1);

    // 找闭合 ```
    const closeIdx = afterLang.indexOf('\n```');
    if (closeIdx === -1) {
      // 未闭合（流式输出中），全部作为代码
      parts.push({ type: 'code-block', content: afterLang, lang: lang || undefined });
      remaining = '';
      break;
    }

    parts.push({ type: 'code-block', content: afterLang.slice(0, closeIdx), lang: lang || undefined });
    remaining = afterLang.slice(closeIdx + 4);
  }

  // 剩余文本 → 行内解析
  if (remaining.length > 0) {
    parts.push(...parseInline(remaining));
  }

  return parts;
}

/** 行内：粗体 + 行内代码 */
function parseInline(text: string): Part[] {
  const parts: Part[] = [];
  let remaining = text;

  while (remaining.length > 0) {
    // 找最近的 ` 或 **
    const tickIdx = remaining.indexOf('`');
    const boldIdx = remaining.indexOf('**');

    const nextTick = tickIdx === -1 ? Infinity : tickIdx;
    const nextBold = boldIdx === -1 ? Infinity : boldIdx;

    if (nextTick === Infinity && nextBold === Infinity) {
      parts.push({ type: 'text', content: remaining });
      break;
    }

    if (nextTick < nextBold) {
      // 行内代码
      if (nextTick > 0) parts.push({ type: 'text', content: remaining.slice(0, nextTick) });
      remaining = remaining.slice(nextTick + 1);
      const endTick = remaining.indexOf('`');
      if (endTick === -1) {
        parts.push({ type: 'code-inline', content: remaining });
        remaining = '';
      } else {
        parts.push({ type: 'code-inline', content: remaining.slice(0, endTick) });
        remaining = remaining.slice(endTick + 1);
      }
    } else {
      // 粗体
      if (nextBold > 0) parts.push({ type: 'text', content: remaining.slice(0, nextBold) });
      remaining = remaining.slice(nextBold + 2);
      const endBold = remaining.indexOf('**');
      if (endBold === -1) {
        parts.push({ type: 'text', content: '**' + remaining });
        remaining = '';
      } else {
        parts.push({ type: 'bold', content: remaining.slice(0, endBold) });
        remaining = remaining.slice(endBold + 2);
      }
    }
  }

  return parts;
}
