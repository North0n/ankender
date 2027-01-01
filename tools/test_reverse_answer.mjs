// Run with node --test tools/test_reverse_answer.mjs. No Anki collection required.
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import test from "node:test";
import { Script } from "node:vm";

const template = readFileSync(new URL("../app/src/main/assets/reverse_answer.html", import.meta.url), "utf8");
const script = new Script(template.match(/<script>([\s\S]*?)<\/script>/)[1], { filename: "reverse_answer.html" });

// Minimal DOM for the template's field reads and generated answer nodes.
function element(tag) {
    return {
        tag, text: "", children: [],
        set textContent(value) { this.text = value; this.children = []; },
        get textContent() { return this.text + this.children.map(child => child.textContent).join(""); },
        appendChild(node) {
            if (node.tag === "fragment") this.children.push(...node.children);
            else this.children.push(node);
        },
    };
}

function field(html) {
    const node = element("div");
    const rows = html.replaceAll("&amp;", "&").split(/<br\s*\/?>/i);
    node.textContent = rows.join("");
    node.cloneNode = () => {
        const copy = rows.slice();
        return {
            querySelectorAll(selector) {
                if (!selector.split(/,\s*/).includes("br")) return [];
                return copy.slice(1).map((_, i) => ({ before(s) { copy[i + 1] = s + copy[i + 1]; } }));
            },
            get textContent() { return copy.join(""); },
        };
    };
    return node;
}

function render(expression, pronunciations) {
    const words = field(expression);
    const fields = { "ak-words": words, "ak-readings": field(pronunciations) };
    const document = {
        getElementById: id => fields[id],
        createElement: element,
        createDocumentFragment: () => element("fragment"),
    };
    script.runInNewContext({ document }, { timeout: 1000 });
    assert.equal(words.text, "", "replace the fallback list");
    return words.children.map(row => {
        assert.equal(row.tag, "div");
        assert.ok(row.children.length <= 1);
        const [ipa] = row.children;
        if (ipa) assert.equal(ipa.tag, "span");
        return ipa ? `${row.text} ${ipa.textContent}` : row.text;
    });
}

test("the English list is readable and IPA is hidden before the script runs", () => {
    assert.match(template, /<div id="ak-words">{{Expression}}<\/div>/);
    assert.match(template, /<div id="ak-readings" hidden>{{Pronunciations}}<\/div>/);
});

const readings = "put off [pʊt ɔːf]<br>delay [dɪˈleɪ]<br>defer [dɪˈfɝ]";

test("each phrase gets one line with its own bracketed IPA", () => {
    assert.deepEqual(render("put off, delay, defer", readings),
        ["put off [pʊt ɔːf]", "delay [dɪˈleɪ]", "defer [dɪˈfɝ]"]);
});

test("edits, deletions and reordering never transfer IPA by position", () => {
    assert.deepEqual(render("DEFER, hold back, put   off", readings),
        ["DEFER [dɪˈfɝ]", "hold back", "put off [pʊt ɔːf]"]);
    assert.deepEqual(render("delay", readings), ["delay [dɪˈleɪ]"]);
});

test("a known phrase with an internal comma wins over a shorter prefix", () => {
    const ipa = "yes [jɛs]<br>yes, please! [jɛs pliːz]<br>don't [doʊnt]";
    assert.deepEqual(render("don't, yes, please!, yes", ipa),
        ["don't [doʊnt]", "yes, please! [jɛs pliːz]", "yes [jɛs]"]);
});

test("manual corrections preserve punctuation and neighboring unknown words", () => {
    assert.deepEqual(render("lead", "lead [liːd]"), ["lead [liːd]"]);
    assert.deepEqual(render("lead, A &amp; B, lead-in", "A &amp; B [eɪ ən biː]<br/>lead [lɛd]"),
        ["lead [lɛd]", "A & B [eɪ ən biː]", "lead-in"]);
    assert.deepEqual(render("delay, defer", "delay []<br>defer [dɪˈfɝ]"), ["delay", "defer [dɪˈfɝ]"]);
    assert.deepEqual(render(",new phrase, ,another,", ""), ["new phrase", "another"]);
});
