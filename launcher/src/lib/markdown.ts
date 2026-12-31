// Описание проекта Modrinth — чужой Markdown вперемешку с HTML. Разбираем в простые блоки текста:
// ни разметка, ни ссылки, ни картинки из него в окно не попадают, поэтому и `{@html}` не нужен.

export interface Span {
  text: string;
  bold?: boolean;
  italic?: boolean;
  code?: boolean;
}

export type Block =
  | { kind: "heading"; level: 1 | 2 | 3; spans: Span[] }
  | { kind: "text"; spans: Span[] }
  | { kind: "list"; ordered: boolean; items: Span[][] }
  | { kind: "code"; text: string };

const ENTITIES: Record<string, string> = { amp: "&", lt: "<", gt: ">", quot: '"', apos: "'", nbsp: " ", mdash: "—", ndash: "–", copy: "©", hellip: "…", bull: "•" };
const MAX_BLOCKS = 220;
/** Строка длиннее — уже не текст; разбор выражениями на ней был бы долгим. */
const MAX_LINE = 5000;

function decode(s: string): string {
  return s.replace(/&(#x[\da-f]{1,6}|#\d{1,7}|[a-z]+);/gi, (all, name: string) => {
    if (name[0] !== "#") return ENTITIES[name.toLowerCase()] ?? all;
    const code = /^#x/i.test(name) ? parseInt(name.slice(2), 16) : parseInt(name.slice(1), 10);
    return code > 0 && code <= 0x10ffff ? String.fromCodePoint(code) : "";
  });
}

/** HTML → Markdown там, где это имеет смысл; остальные теги убираем, текст внутри оставляем. */
function flatten(src: string): string {
  return src
    .replace(/\r\n?/g, "\n")
    .replace(/<!--[\s\S]*?(?:-->|$)/g, "")
    .replace(/<(script|style|iframe|svg|video)\b[\s\S]*?(?:<\/\1\s*>|$)/gi, "")
    .replace(/<h([1-6])\b[^>]*>/gi, (_, n: string) => `\n\n${"#".repeat(Number(n))} `)
    .replace(/<li\b[^>]*>/gi, "\n- ")
    .replace(/<br\s*\/?>/gi, "\n")
    .replace(/<\/?(?:b|strong)\s*>/gi, "**")
    .replace(/<\/(?:p|div|h[1-6]|ul|ol|table|tr|details|summary|center|blockquote)\s*>|<hr\b[^>]*>/gi, "\n\n")
    .replace(/<\/?[a-z][^<>]*>/gi, "");
}

function links(s: string): string {
  return s
    .replace(/!\[[^\]]*\](?:\([^)\s]*(?:\s+"[^"]*")?\)|\[[^\]]*\])/g, "")
    .replace(/\[([^\]]*)\](?:\([^)\s]*(?:\s+"[^"]*")?\)|\[[^\]]*\])/g, "$1")
    .replace(/<?https?:\/\/[^\s>)]+>?/g, (u) => u.replace(/[<>]/g, ""));
}

export function parseSpans(line: string): Span[] {
  const out: Span[] = [];
  const push = (text: string, style: Omit<Span, "text"> = {}) => {
    if (text) out.push({ text: style.code ? text : decode(text), ...style });
  };
  // Код внутри строки — раньше всего: в нём звёздочки и скобки значат сами себя.
  for (const [i, part] of line.slice(0, MAX_LINE).split(/`([^`\n]+)`/).entries()) {
    if (i % 2) {
      push(part, { code: true });
      continue;
    }
    const re = /(\*\*\*|___)(?=\S)(.+?)\1|(\*\*|__)(?=\S)(.+?)\3|(?<![\w*])([*_])(?=\S)([^*_]+?)\5(?![\w*])|~~(.+?)~~/g;
    const text = links(part);
    let last = 0;
    for (const m of text.matchAll(re)) {
      push(text.slice(last, m.index).replace(/\*\*/g, ""));
      if (m[2]) push(m[2], { bold: true, italic: true });
      else if (m[4]) push(m[4].replace(/(^|\s)[*_]|[*_](?=\s|$)/g, "$1"), { bold: true });
      else if (m[6]) push(m[6], { italic: true });
      else push(m[7] ?? "");
      last = m.index + m[0].length;
    }
    push(text.slice(last).replace(/\*\*/g, ""));
  }
  return out;
}

const blank = (spans: Span[]) => spans.every((s) => !s.text.trim());

export function parseMarkdown(src: string): Block[] {
  const blocks: Block[] = [];
  let para: string[] = [];
  let list: { ordered: boolean; items: string[] } | null = null;

  const flush = () => {
    if (para.length) {
      const spans = parseSpans(para.join("\n"));
      if (!blank(spans)) blocks.push({ kind: "text", spans });
      para = [];
    }
    if (list) {
      const items = list.items.map(parseSpans).filter((s) => !blank(s));
      if (items.length) blocks.push({ kind: "list", ordered: list.ordered, items });
      list = null;
    }
  };

  // Блоки кода не трогаем: убирать в них теги нельзя.
  const parts = src.split(/^[ \t]*(?:```|~~~)[^\n]*$/m);
  const lines = parts.flatMap<{ text: string } | { code: string }>((p, i) => (i % 2 ? [{ code: p.replace(/^\n|\n$/g, "") }] : flatten(p).split("\n").map((text) => ({ text }))));
  for (const l of lines) {
    if (blocks.length >= MAX_BLOCKS) break;
    if ("code" in l) {
      flush();
      if (l.code.trim()) blocks.push({ kind: "code", text: l.code });
      continue;
    }
    const line = l.text.trim();
    const heading = /^(#{1,6})\s+(.*?)\s*#*$/.exec(line);
    const item = /^(?:([-*+])|\d{1,3}[.)])\s+(.*)$/.exec(line);
    // Линии, подчёркивания заголовков и строки-разделители таблиц.
    if (!line || /^([-*_=]\s*){3,}$/.test(line) || /^\|?[\s:|-]+\|[\s:|-]*$/.test(line)) flush();
    else if (heading) {
      flush();
      const spans = parseSpans(heading[2]);
      if (!blank(spans)) blocks.push({ kind: "heading", level: Math.min(3, heading[1].length) as 1 | 2 | 3, spans });
    } else if (item) {
      const ordered = !item[1];
      if (para.length || (list && list.ordered !== ordered)) flush();
      (list ??= { ordered, items: [] }).items.push(item[2]);
    } else {
      const text = line.replace(/^(?:>\s?)+/, "").replace(/^\||\|$/g, "").replace(/\s*\|\s*/g, " · ");
      if (list && /^\s/.test(l.text)) list.items[list.items.length - 1] += ` ${text}`;
      else {
        if (list) flush();
        para.push(text);
      }
    }
  }
  flush();
  return blocks.slice(0, MAX_BLOCKS);
}
