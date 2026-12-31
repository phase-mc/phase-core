import { describe, expect, it } from "vitest";
import { parseMarkdown, parseSpans, type Block } from "./markdown";

const text = (b: Block) => (b.kind === "code" ? b.text : b.kind === "list" ? b.items.map((i) => i.map((s) => s.text).join("")).join("|") : b.spans.map((s) => s.text).join(""));
const shape = (src: string) => parseMarkdown(src).map((b) => [b.kind, text(b)]);

describe("parseMarkdown", () => {
  it("reads headings, paragraphs, lists and code", () => {
    expect(shape("# Title #\nOne\ntwo\n\n- a\n- b\n  more\n1. x\n\n```json\n<b>{}</b>\n```\nend")).toEqual([
      ["heading", "Title"],
      ["text", "One\ntwo"],
      ["list", "a|b more"],
      ["list", "x"],
      ["code", "<b>{}</b>"],
      ["text", "end"],
    ]);
  });
  it("keeps the words of HTML and drops tags, scripts, comments and pictures", () => {
    expect(shape('<center><h2>Hi &amp; bye</h2></center><script>alert(1)</script><!-- x --><p>Go <a href="https://a.b">there</a><img src=x onerror=alert(1)></p><ul><li>one</li><li>two</li></ul>')).toEqual([
      ["heading", "Hi & bye"],
      ["text", "Go there"],
      ["list", "one|two"],
    ]);
    expect(shape("[![badge](https://x/y.png)](https://x) [site](https://x \"t\") ![](a.png)")).toEqual([["text", " site "]]);
  });
  it("never leaves a tag that could be markup: the text is shown as text", () => {
    expect(shape("&lt;script&gt;alert(1)&lt;/script&gt;")).toEqual([["text", "<script>alert(1)</script>"]]);
    expect(shape("<<b>script>x")).toEqual([["text", "<script>x"]]);
  });
  it("skips rules and table separators", () => {
    expect(shape("| a | b |\n|---|:-:|\n| 1 | 2 |\n\n---\n***")).toEqual([
      ["text", " a · b "],
      ["text", " 1 · 2 "],
    ]);
  });
  it("copes with an endless or broken text", () => {
    expect(parseMarkdown("- x\n\ny\n\n".repeat(2000)).length).toBeLessThanOrEqual(220);
    expect(shape("<!-- never closed")).toEqual([]);
    expect(shape("```\nnever closed")).toEqual([["code", "never closed"]]);
  });
});

describe("parseSpans", () => {
  it("marks bold, italic and code", () => {
    expect(parseSpans("a **b** *c* `**d**` ***e***")).toEqual([
      { text: "a " },
      { text: "b", bold: true },
      { text: " " },
      { text: "c", italic: true },
      { text: " " },
      { text: "**d**", code: true },
      { text: " " },
      { text: "e", bold: true, italic: true },
    ]);
  });
  it("leaves names with underscores and lone stars alone", () => {
    expect(parseSpans("phase_core_mod 2 * 3 * 4")).toEqual([{ text: "phase_core_mod 2 * 3 * 4" }]);
  });
});
