import { EditorState, Compartment, StateField, StateEffect, RangeSet } from "@codemirror/state";
import { EditorView, keymap, lineNumbers, highlightActiveLine, highlightActiveLineGutter, drawSelection,
  rectangularSelection, crosshairCursor, dropCursor, Decoration, ViewPlugin, GutterMarker, gutter } from "@codemirror/view";
import { defaultKeymap, history, historyKeymap, indentWithTab, undo, redo, toggleComment, selectAll,
  deleteCharBackward, cursorCharLeft, cursorCharRight, cursorLineUp, cursorLineDown, indentMore, indentLess } from "@codemirror/commands";
import { python } from "@codemirror/lang-python";
import { syntaxHighlighting, HighlightStyle, indentOnInput, bracketMatching, foldGutter, foldKeymap,
  foldAll, unfoldAll, indentUnit, syntaxTree } from "@codemirror/language";
import { closeBrackets, closeBracketsKeymap, autocompletion, completionKeymap, completionStatus,
  acceptCompletion, closeCompletion } from "@codemirror/autocomplete";
import { searchKeymap, highlightSelectionMatches, openSearchPanel, closeSearchPanel, gotoLine,
  search, searchPanelOpen } from "@codemirror/search";
import { tags as t } from "@lezer/highlight";

const A = window.AndroidBridge || null;
const send = (fn, ...args) => { try { if (A && A[fn]) A[fn](...args); } catch (e) { /* ignore */ } };

/* ---------------------------------------------------------------- python vocabulary */
const KW_DETAIL = {
  for: "Loop statement", while: "Loop statement", if: "Conditional", elif: "Conditional", else: "Conditional",
  def: "Function definition", class: "Class definition", return: "Return value", import: "Import statement",
  from: "Import statement", try: "Exception handling", except: "Exception handling", finally: "Exception handling",
  with: "Context manager", lambda: "Anonymous function", yield: "Generator", pass: "No-op", break: "Loop control",
  continue: "Loop control", raise: "Raise exception", assert: "Assertion", global: "Scope", nonlocal: "Scope",
  async: "Async", await: "Async", True: "Boolean value", False: "Boolean value", None: "Null value",
  in: "Membership", is: "Identity", not: "Logical", and: "Logical", or: "Logical", as: "Alias", del: "Delete",
  match: "Pattern matching", case: "Pattern matching",
};
const KEYWORDS = Object.keys(KW_DETAIL);
const FUNCS = ("abs aiter all anext any ascii bin breakpoint callable chr compile delattr dir divmod enumerate eval exec " +
  "filter format getattr globals hasattr hash help hex id input isinstance issubclass iter len locals map max min next " +
  "oct open ord pow print repr reversed round setattr sorted sum vars zip __import__").split(" ");
const CLASSES = ("bool bytearray bytes classmethod complex dict float frozenset int list memoryview object property " +
  "range set slice staticmethod str super tuple type BaseException Exception ArithmeticError AssertionError AttributeError " +
  "EOFError FileNotFoundError ImportError IndexError KeyError KeyboardInterrupt LookupError ModuleNotFoundError NameError " +
  "NotImplementedError OSError OverflowError PermissionError RecursionError RuntimeError StopIteration SyntaxError " +
  "SystemExit TypeError UnicodeError ValueError ZeroDivisionError").split(" ");
const CONSTS = ["Ellipsis", "NotImplemented", "__name__", "__file__", "__doc__"];

const memberCache = new Map();
let moduleCache = null;
function members(mod) {
  if (memberCache.has(mod)) return memberCache.get(mod);
  let r = [];
  try { r = JSON.parse(A ? A.members(mod) : "[]"); } catch (e) { r = []; }
  memberCache.set(mod, r);
  return r;
}
function modules() {
  if (moduleCache) return moduleCache;
  try { moduleCache = JSON.parse(A ? A.modules() : "[]"); } catch (e) { moduleCache = []; }
  return moduleCache;
}

function importMap(text) {
  const map = {};
  let m;
  const reImp = /^\s*import\s+(.+)$/gm;
  while ((m = reImp.exec(text))) {
    for (const part of m[1].split(",")) {
      const mm = /^\s*([\w.]+)(?:\s+as\s+(\w+))?\s*$/.exec(part);
      if (mm) { map[mm[2] || mm[1].split(".")[0]] = mm[2] ? mm[1] : mm[1].split(".")[0]; }
    }
  }
  const reFrom = /^\s*from\s+([\w.]+)\s+import\s+([^#\n(]+)/gm;
  while ((m = reFrom.exec(text))) {
    for (const part of m[2].split(",")) {
      const mm = /^\s*(\w+)(?:\s+as\s+(\w+))?\s*$/.exec(part);
      if (mm) map[mm[2] || mm[1]] = m[1] + "." + mm[1];
    }
  }
  return map;
}

function userSymbols(text, skipWord) {
  const out = new Map();
  const add = (n, type, detail) => { if (n && n !== skipWord && !out.has(n)) out.set(n, { type, detail }); };
  let m;
  const body = text.length > 600000 ? text.slice(0, 600000) : text;
  const reDef = /\bdef\s+(\w+)\s*\(([^)]*)\)/g;
  while ((m = reDef.exec(body))) {
    add(m[1], "function", "function");
    for (const p of m[2].split(",")) { const pn = /^\s*\*{0,2}(\w+)/.exec(p); if (pn) add(pn[1], "variable", "parameter"); }
  }
  const reCls = /\bclass\s+(\w+)/g;
  while ((m = reCls.exec(body))) add(m[1], "class", "class");
  const reAsg = /^\s*([A-Za-z_]\w*(?:\s*,\s*[A-Za-z_]\w*)*)\s*(?::[^=\n]+)?=(?!=)/gm;
  while ((m = reAsg.exec(body))) for (const n of m[1].split(",")) add(n.trim(), "variable", "variable");
  const reFor = /\bfor\s+([A-Za-z_]\w*(?:\s*,\s*[A-Za-z_]\w*)*)\s+in\b/g;
  while ((m = reFor.exec(body))) for (const n of m[1].split(",")) add(n.trim(), "variable", "loop variable");
  const reAs = /\bas\s+(\w+)/g;
  while ((m = reAs.exec(body))) add(m[1], "variable", "alias");
  return out;
}

function pySource(ctx) {
  const { state, pos } = ctx;
  const node = syntaxTree(state).resolveInner(pos, -1).name;
  if (node === "Comment" || node === "String" || node === "FormatString") return null;
  const line = state.doc.lineAt(pos);
  const before = line.text.slice(0, pos - line.from);
  let m;
  const startsWith = (list, p) => list.filter(x => x.label.startsWith(p));

  if ((m = /^\s*from\s+([\w.]+)\s+import\s+(?:[\w\s,]*,\s*)?(\w*)$/.exec(before))) {
    const opts = members(m[1]).map(x => ({ label: x[0], type: x[1], detail: m[1] }));
    return { from: pos - m[2].length, options: startsWith(opts, m[2]), filter: false };
  }
  if ((m = /^\s*(?:import|from)\s+(?:[\w\s,]*,\s*)?([\w.]*)$/.exec(before)) && !/\bimport\b.*\bimport\b/.test(before)) {
    const opts = modules().map(n => ({ label: n, type: "module", detail: "module" }));
    return { from: pos - m[1].length, options: startsWith(opts, m[1]).slice(0, 80), filter: false };
  }
  if ((m = /([A-Za-z_]\w*(?:\.[A-Za-z_]\w*)*)\.(\w*)$/.exec(before))) {
    const chain = m[1].split(".");
    const map = importMap(state.doc.toString());
    const base = map[chain[0]];
    if (!base) return null;
    const mod = [base].concat(chain.slice(1)).join(".");
    const opts = members(mod).map(x => ({ label: x[0], type: x[1], detail: mod }));
    return { from: pos - m[2].length, options: startsWith(opts, m[2]).slice(0, 120), filter: false };
  }
  m = /[A-Za-z_]\w*$/.exec(before);
  if (!m && !ctx.explicit) return null;
  const word = m ? m[0] : "";
  if (/\.\s*$/.test(before.slice(0, before.length - word.length))) return null;
  if (!word && !ctx.explicit) return null;
  const opts = [];
  for (const [n, v] of userSymbols(state.doc.toString(), word)) opts.push({ label: n, type: v.type, detail: v.detail });
  for (const k of KEYWORDS) opts.push({ label: k, type: "keyword", detail: KW_DETAIL[k] });
  for (const f of FUNCS) opts.push({ label: f, type: "function", detail: "Built-in function" });
  for (const c of CLASSES) opts.push({ label: c, type: "class", detail: "Built-in class" });
  for (const c of CONSTS) opts.push({ label: c, type: "constant", detail: "Built-in constant" });
  for (const [alias] of Object.entries(importMap(state.doc.toString()))) opts.push({ label: alias, type: "module", detail: "imported" });
  const seen = new Set();
  const res = opts.filter(o => o.label.startsWith(word) && !(o.label === word && !ctx.explicit) && !seen.has(o.label) && seen.add(o.label));
  const rank = { variable: 0, function: 0, class: 0, module: 1, keyword: 2, constant: 3 };
  // user symbols first (they were pushed first), then keywords/builtins alphabetically
  const user = res.slice(0, Array.from(userSymbols(state.doc.toString(), word).keys()).filter(k => k.startsWith(word)).length);
  const rest = res.slice(user.length).sort((a, b) => (rank[a.type] ?? 4) - (rank[b.type] ?? 4) || a.label.localeCompare(b.label));
  return { from: pos - word.length, options: user.concat(rest).slice(0, 80), filter: false };
}

/* ---------------------------------------------------------------- state: breakpoints and highlighted lines */
const bpEffect = StateEffect.define();
class BpMarker extends GutterMarker { toDOM() { const d = document.createElement("div"); d.className = "bp-dot"; return d; } }
const bpMarker = new BpMarker();
const bpField = StateField.define({
  create: () => RangeSet.empty,
  update(set, tr) {
    set = set.map(tr.changes);
    for (const e of tr.effects) if (e.is(bpEffect)) {
      if (e.value.on) set = set.update({ add: [bpMarker.range(e.value.pos)] });
      else set = set.update({ filter: (from) => from !== e.value.pos });
    }
    return set;
  },
});
function hasBp(state, from) { let has = false; state.field(bpField).between(from, from, () => { has = true; }); return has; }
function toggleBpAt(view, from) { view.dispatch({ effects: bpEffect.of({ pos: from, on: !hasBp(view.state, from) }) }); }
function bpLines(state) {
  const out = []; const it = state.field(bpField).iter();
  while (it.value) { out.push(state.doc.lineAt(it.from).number); it.next(); }
  return out;
}

const setMarks = StateEffect.define();
const markField = StateField.define({
  create: () => ({ exec: 0, err: 0 }),
  update(v, tr) { for (const e of tr.effects) if (e.is(setMarks)) v = Object.assign({}, v, e.value); return v; },
  provide: (f) => EditorView.decorations.compute([f, "doc"], (state) => {
    const v = state.field(f); const ds = [];
    const push = (n, cls) => { if (n >= 1 && n <= state.doc.lines) ds.push(Decoration.line({ class: cls }).range(state.doc.line(n).from)); };
    if (v.exec === v.err) { push(v.err, "cm-err-line"); } else {
      if (v.exec < v.err || !v.err) { push(v.exec, "cm-exec-line"); push(v.err, "cm-err-line"); } else { push(v.err, "cm-err-line"); push(v.exec, "cm-exec-line"); }
    }
    return Decoration.set(ds, true);
  }),
});

/* indentation guides: line decoration using a repeating gradient measured in 'ch' */
function guidesFor(tab) {
  return ViewPlugin.fromClass(class {
    constructor(view) { this.decorations = this.build(view); }
    update(u) { if (u.docChanged || u.viewportChanged) this.decorations = this.build(u.view); }
    build(view) {
      const ds = [];
      for (const { from, to } of view.visibleRanges) {
        for (let pos = from; pos <= to;) {
          const line = view.state.doc.lineAt(pos);
          const m = /^[ \t]*/.exec(line.text)[0];
          const w = m.replace(/\t/g, " ".repeat(tab)).length;
          if (w >= tab) {
            ds.push(Decoration.line({ attributes: { style:
              `background-image:repeating-linear-gradient(to right,var(--guide) 0,var(--guide) 1px,transparent 1px,transparent ${tab}ch);` +
              `background-size:${Math.floor(w / tab) * tab}ch 100%;background-repeat:no-repeat` } }).range(line.from));
          }
          pos = line.to + 1;
        }
      }
      return Decoration.set(ds, true);
    }
  }, { decorations: (v) => v.decorations });
}

/* ---------------------------------------------------------------- theme */
function themeExt(p) {
  const hl = HighlightStyle.define([
    { tag: [t.keyword, t.controlKeyword, t.operatorKeyword, t.definitionKeyword, t.moduleKeyword, t.modifier], color: p.keyword },
    { tag: [t.function(t.variableName), t.function(t.definition(t.variableName)), t.function(t.propertyName)], color: p.func },
    { tag: [t.string, t.special(t.string)], color: p.string },
    { tag: t.number, color: p.number },
    { tag: [t.comment, t.lineComment, t.blockComment], color: p.comment, fontStyle: "italic" },
    { tag: [t.className, t.definition(t.className), t.typeName], color: p.cls },
    { tag: [t.operator, t.arithmeticOperator, t.logicOperator, t.compareOperator, t.definitionOperator, t.punctuation], color: p.operator },
    { tag: [t.bool, t.null, t.atom, t.self, t.constant(t.variableName)], color: p.constant },
    { tag: t.invalid, color: p.error },
  ]);
  return [
    EditorView.theme({
      "&": { color: p.fg, backgroundColor: p.bg },
      ".cm-content": { caretColor: p.cursor },
      ".cm-cursor, .cm-dropCursor": { borderLeftColor: p.cursor },
      "&.cm-focused .cm-selectionBackground, .cm-selectionBackground, .cm-content ::selection": { backgroundColor: p.selection + " !important" },
      ".cm-activeLine": { backgroundColor: p.lineHl },
      ".cm-gutters": { backgroundColor: p.bg, color: p.gutterFg, border: "none" },
      ".cm-activeLineGutter": { backgroundColor: p.lineHl, color: p.fg },
      ".cm-tooltip": { backgroundColor: p.panel || p.lineHl, border: "1px solid " + (p.border || "#30363D"), color: p.fg },
      ".cm-tooltip.cm-tooltip-autocomplete": { borderRadius: "10px", overflow: "hidden", boxShadow: "0 6px 24px rgba(0,0,0,.55)", minWidth: "240px" },
      ".cm-tooltip-autocomplete ul li": { display: "flex", alignItems: "center", gap: "28px", padding: "7px 14px !important", lineHeight: "1.3" },
      ".cm-tooltip-autocomplete ul li + li": { borderTop: "1px solid rgba(139,148,158,.12)" },
      ".cm-tooltip-autocomplete ul li[aria-selected]": { backgroundColor: p.selection, color: p.fg },
      ".cm-completionIcon": { display: "none !important" },
      ".cm-completionLabel": { fontWeight: "600", color: p.fg },
      ".cm-completionMatchedText": { textDecoration: "none !important" },
      ".cm-completionDetail": { marginLeft: "auto !important", paddingLeft: "12px", fontStyle: "normal !important", fontFamily: "system-ui, sans-serif", fontSize: "0.82em", color: p.gutterFg || "#8B949E", whiteSpace: "nowrap" },
      ".cmo-keyword .cm-completionLabel": { color: p.keyword },
      ".cmo-function .cm-completionLabel, .cmo-method .cm-completionLabel": { color: p.func },
      ".cmo-class .cm-completionLabel, .cmo-type .cm-completionLabel": { color: p.cls },
      ".cmo-constant .cm-completionLabel": { color: p.constant },
      ".cmo-module .cm-completionLabel": { color: p.string },
      ".cmo-variable .cm-completionLabel, .cmo-property .cm-completionLabel": { color: p.number },
      ".cm-panels": { backgroundColor: p.panel || p.lineHl, color: p.fg },
      ".cm-panels input, .cm-panels button": { color: p.fg, backgroundColor: p.bg, border: "1px solid " + (p.border || "#30363D") },
      ".cm-searchMatch": { backgroundColor: "#E3B34155" },
      ".cm-searchMatch-selected": { backgroundColor: "#35D6A066" },
      "&.cm-focused .cm-matchingBracket": { backgroundColor: p.selection, outline: "1px solid " + p.cursor },
    }, { dark: !!p.dark }),
    syntaxHighlighting(hl),
  ];
}

/* ---------------------------------------------------------------- configuration */
let cfg = { lineNumbers: true, folding: true, wrap: false, autocomplete: true, autoBrackets: true, autoQuotes: true,
  autoIndent: true, guides: true, tabSize: 4, indentWidth: 4, activeLine: true, autosaveDelay: 1500, contextMenu: true };
const dyn = new Compartment(), themeC = new Compartment(), roC = new Compartment();
let palette = { dark: true, bg: "#0D1117", fg: "#E6EDF3", gutterFg: "#6E7681", selection: "#193B63", cursor: "#35D6A0", lineHl: "#161B22",
  keyword: "#D2A8FF", func: "#79C0FF", string: "#7EE787", number: "#A5D6A7", comment: "#8B949E", cls: "#56D4DD", operator: "#B1BAC4", constant: "#FFA657", error: "#FF5555" };

const tabs = new Map(); // id -> { state, large, dirty, timer }
let current = null, view = null;

/* Small floating "Close | Turn off" pill that follows the suggestion popup. */
const acBar = ViewPlugin.fromClass(class {
  constructor(v) {
    this.v = v; this.raf = 0;
    this.el = document.createElement("div");
    this.el.id = "ac-bar";
    this.el.innerHTML = '<span data-a="close">\u2715 Close</span><span data-a="off">Turn off</span>';
    this.el.addEventListener("mousedown", (e) => e.preventDefault());   // keep the editor focused
    this.el.addEventListener("pointerdown", (e) => {
      e.preventDefault(); e.stopPropagation();
      const a = e.target && e.target.getAttribute ? e.target.getAttribute("data-a") : null;
      if (a === "close") closeCompletion(this.v);
      else if (a === "off") { send("disableAutocomplete"); closeCompletion(this.v); cfg.autocomplete = false; applyDyn(); }
    });
    document.body.appendChild(this.el);
  }
  update() { cancelAnimationFrame(this.raf); this.raf = requestAnimationFrame(() => this.place()); }
  place() {
    const tip = document.querySelector(".cm-tooltip-autocomplete");
    if (!tip || completionStatus(this.v.state) !== "active") { this.el.style.display = "none"; return; }
    const r = tip.getBoundingClientRect();
    this.el.style.display = "flex";
    const h = this.el.offsetHeight || 28;
    let top = r.top - h - 6; if (top < 4) top = r.bottom + 6;
    this.el.style.top = top + "px";
    this.el.style.left = Math.max(4, r.right - this.el.offsetWidth) + "px";
  }
  destroy() { cancelAnimationFrame(this.raf); this.el.remove(); }
});

function dynBundle(large) {
  const e = [];
  if (cfg.lineNumbers) e.push(lineNumbers({ domEventHandlers: { mousedown: (v, line) => { toggleBpAt(v, line.from); return true; } } }));
  if (cfg.folding && !large) e.push(foldGutter());
  if (cfg.wrap && !large) e.push(EditorView.lineWrapping);
  if (cfg.activeLine) e.push(highlightActiveLine(), highlightActiveLineGutter());
  if (cfg.autoIndent) e.push(indentOnInput());
  if (!large) e.push(bracketMatching());
  const br = [];
  if (cfg.autoBrackets) br.push("(", "[", "{");
  if (cfg.autoQuotes) br.push("'", '"');
  if (br.length) e.push(closeBrackets({ brackets: br }));
  if (cfg.autocomplete && !large) e.push(autocompletion({ override: [pySource], activateOnTyping: true, maxRenderedOptions: 60, icons: false, optionClass: (c) => "cmo-" + (c.type || "text") }), acBar);
  if (cfg.guides && !large) e.push(guidesFor(cfg.tabSize));
  e.push(EditorState.tabSize.of(cfg.tabSize), indentUnit.of(" ".repeat(cfg.indentWidth)));
  return e;
}

function baseExtensions(id, large) {
  return [
    bpField, markField,
    gutter({ class: "cm-bp-gutter", markers: (v) => v.state.field(bpField), initialSpacer: () => bpMarker,
      domEventHandlers: { mousedown: (v, line) => { toggleBpAt(v, line.from); return true; } } }),
    history(), drawSelection(), dropCursor(), rectangularSelection(), crosshairCursor(),
    EditorState.allowMultipleSelections.of(true),
    highlightSelectionMatches(), search({ top: true }),
    python(),
    keymap.of([
      { key: "Tab", run: (v) => (completionStatus(v.state) === "active" ? acceptCompletion(v) : false) },
      indentWithTab, ...closeBracketsKeymap, ...completionKeymap, ...searchKeymap, ...foldKeymap, ...historyKeymap, ...defaultKeymap,
    ]),
    dyn.of(dynBundle(large)), themeC.of(themeExt(palette)), roC.of(EditorState.readOnly.of(readOnly)),
    EditorView.updateListener.of((u) => {
      if (!current) return;
      const tab = tabs.get(current);
      if (u.docChanged) {
        if (u.view.state.field(markField).err) u.view.dispatch({ effects: setMarks.of({ err: 0 }) });
        if (!tab.dirty) { tab.dirty = true; send("onDirty", current, true); }
        clearTimeout(tab.timer);
        const id = current;
        tab.timer = setTimeout(() => send("onIdle", id), cfg.autosaveDelay);
      }
      if (u.selectionSet || u.docChanged) {
        const h = u.state.selection.main.head; const l = u.state.doc.lineAt(h);
        send("onCursor", current, l.number, h - l.from + 1);
      }
      if (u.transactions.some(tr => tr.effects.some(e => e.is(bpEffect))) || (u.docChanged && u.state.field(bpField).size)) {
        send("onBreakpoints", current, JSON.stringify(bpLines(u.state)));
      }
    }),
  ];
}
let readOnly = false;

function ensureView() {
  if (view) return;
  view = new EditorView({ parent: document.getElementById("editor"), state: EditorState.create({ doc: "" }) });
}
function applyDyn() {
  if (!view || !current) return;
  const tab = tabs.get(current);
  view.dispatch({ effects: [dyn.reconfigure(dynBundle(tab.large)), themeC.reconfigure(themeExt(palette)), roC.reconfigure(EditorState.readOnly.of(readOnly))] });
}
function applyCssVars(c) {
  const r = document.documentElement.style;
  if (c.fontSize) r.setProperty("--fs", c.fontSize + "px");
  if (c.lineSpacing) r.setProperty("--lh", String(c.lineSpacing));
  if (c.fontFamily) r.setProperty("--ff", c.fontFamily);
  if (c.acFontSize) r.setProperty("--ac-fs", c.acFontSize + "px");
  if (c.acRows) r.setProperty("--ac-rows", String(c.acRows));
  if (c.cursorStyle) r.setProperty("--cursorw", c.cursorStyle === "block" ? "0.6em" : c.cursorStyle === "thick" ? "4px" : "2px");
}

/* ---------------------------------------------------------------- public API (called from Kotlin) */
const cmds = {
  undo: () => undo(view), redo: () => redo(view), selectAll: () => selectAll(view),
  find: () => openSearchPanel(view), replace: () => openSearchPanel(view), goto: () => gotoLine(view),
  comment: () => toggleComment(view), foldAll: () => foldAll(view), unfoldAll: () => unfoldAll(view),
  toggleBp: () => { const l = view.state.doc.lineAt(view.state.selection.main.head); toggleBpAt(view, l.from); },
  left: () => cursorCharLeft(view), right: () => cursorCharRight(view), up: () => cursorLineUp(view), down: () => cursorLineDown(view),
  indent: () => indentMore(view), dedent: () => indentLess(view), deleteSel: () => deleteCharBackward(view),
};

window.PyCode = {
  setConfig(c) { cfg = Object.assign(cfg, c); applyCssVars(c); applyDyn(); },
  setTheme(p) {
    palette = p; const r = document.documentElement.style;
    r.setProperty("--exec", p.exec || "#173B55"); r.setProperty("--errbg", p.errBg || "rgba(255,85,85,.28)");
    document.body.style.background = p.bg; applyDyn();
  },
  openTab(id, text, opts) {
    ensureView(); opts = opts || {};
    if (!tabs.has(id)) {
      const large = !!opts.large;
      const state = EditorState.create({ doc: text, extensions: baseExtensions(id, large) });
      tabs.set(id, { state, large, dirty: false, timer: null });
    }
    this.switchTab(id, opts.line, opts.col);
    if (opts.breakpoints && opts.breakpoints.length) this.setBreakpoints(id, opts.breakpoints);
  },
  switchTab(id, line, col) {
    ensureView(); const tab = tabs.get(id); if (!tab) return;
    if (current && tabs.has(current)) tabs.get(current).state = view.state;
    current = id; view.setState(tab.state); applyDyn();
    if (line) this.gotoLine(line, col); else view.focus();
  },
  closeTab(id) { const t0 = tabs.get(id); if (t0) clearTimeout(t0.timer); tabs.delete(id); if (current === id) current = null; },
  getText(id) { if (id === current) return view.state.doc.toString(); const t0 = tabs.get(id); return t0 ? t0.state.doc.toString() : ""; },
  setText(id, text) {
    const t0 = tabs.get(id); if (!t0) return;
    if (id === current) { view.dispatch({ changes: { from: 0, to: view.state.doc.length, insert: text } }); t0.dirty = false; }
    else t0.state = t0.state.update({ changes: { from: 0, to: t0.state.doc.length, insert: text } }).state;
  },
  markClean(id) { const t0 = tabs.get(id); if (t0) t0.dirty = false; },
  setReadOnly(v) { readOnly = !!v; applyDyn(); },
  setExecLine(n) { if (view) { view.dispatch({ effects: setMarks.of({ exec: n }) }); if (n > 0) this.gotoLine(n, 1, true); } },
  setErrorLine(n) { if (view) { view.dispatch({ effects: setMarks.of({ err: n }) }); if (n > 0) this.gotoLine(n, 1, true); } },
  clearMarks() {
    if (!view) return;
    for (const [id, t0] of tabs) if (id !== current) t0.state = t0.state.update({ effects: setMarks.of({ exec: 0, err: 0 }) }).state;
    view.dispatch({ effects: setMarks.of({ exec: 0, err: 0 }) });
  },
  gotoLine(n, col, keepFocus) {
    if (!view) return; n = Math.max(1, Math.min(n, view.state.doc.lines));
    const l = view.state.doc.line(n); const pos = Math.min(l.from + Math.max((col || 1) - 1, 0), l.to);
    view.dispatch({ selection: { anchor: pos }, effects: EditorView.scrollIntoView(pos, { y: "center" }) });
    if (!keepFocus) view.focus();
  },
  setBreakpoints(id, lines) {
    if (id !== current) return;
    for (const n of lines) if (n >= 1 && n <= view.state.doc.lines) { const f = view.state.doc.line(n).from; if (!hasBp(view.state, f)) view.dispatch({ effects: bpEffect.of({ pos: f, on: true }) }); }
  },
  breakpoints() { return view ? JSON.stringify(bpLines(view.state)) : "[]"; },
  cmd(name) { if (view && cmds[name]) { cmds[name](); return true; } return false; },
  insert(text) { if (view) view.dispatch(view.state.replaceSelection(text), { scrollIntoView: true, userEvent: "input.paste" }); },
  getSelection() { return view ? view.state.sliceDoc(view.state.selection.main.from, view.state.selection.main.to) : ""; },
  focus() { if (view) view.focus(); },
  escape() {
    if (!view) return false;
    if (completionStatus(view.state)) { view.dispatch({ effects: [] }); return false; } // let CM close the popup
    if (searchPanelOpen(view.state)) { closeSearchPanel(view); return true; }
    return false;
  },
};

/* ---------------------------------------------------------------- mouse context menu (right click) */
const menu = document.getElementById("ctxmenu");
function showMenu(x, y) {
  const items = [["Cut", () => { const s = PyCode.getSelection(); if (s) { send("clipSet", s); cmds.deleteSel(); } }],
    ["Copy", () => { const s = PyCode.getSelection(); if (s) send("clipSet", s); }],
    ["Paste", () => { const s = A ? A.clipGet() : ""; if (s) PyCode.insert(s); }],
    ["Select all", () => cmds.selectAll()], ["Toggle comment", () => cmds.comment()], ["Find / replace", () => cmds.find()]];
  menu.innerHTML = "";
  for (const [label, fn] of items) { const d = document.createElement("div"); d.textContent = label; d.onclick = () => { menu.style.display = "none"; fn(); view.focus(); }; menu.appendChild(d); }
  menu.style.display = "block";
  menu.style.left = Math.min(x, window.innerWidth - 180) + "px"; menu.style.top = Math.min(y, window.innerHeight - 260) + "px";
}
document.addEventListener("contextmenu", (e) => { if (!cfg.contextMenu) return; e.preventDefault(); showMenu(e.clientX, e.clientY); });
document.addEventListener("mousedown", (e) => { if (!menu.contains(e.target)) menu.style.display = "none"; });

document.addEventListener("keydown", (e) => { if (e.key === "Escape" && !e.defaultPrevented) send("onEscape"); });
ensureView();
send("onReady");
