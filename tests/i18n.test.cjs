const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const test = require("node:test");
const vm = require("node:vm");

const frontend = path.join(__dirname, "../frontend");
const source = fs.readFileSync(path.join(frontend, "js/i18n.js"), "utf8");

function setup(saved = "en") {
    const storage = new Map([["inventory-language", saved]]);
    const events = new Map();
    const nodes = [];
    const texts = [];
    function element(tag = "div") {
        const fields = new Map();
        const handlers = new Map();
        const item = {
            tag, handlers, children: [],
            classList: { contains: () => false, add() {} },
            append(child) { this.children.push(child); },
            setAttribute(name, value) { fields.set(name, value); },
            getAttribute(name) { return fields.get(name) ?? null; },
            addEventListener(name, callback) { handlers.set(name, callback); },
            set textContent(value) {
                if (this.firstChild) texts.splice(texts.indexOf(this.firstChild), 1);
                this.firstChild = value ? { data: value } : null;
                if (this.firstChild) texts.push(this.firstChild);
            },
            get textContent() { return this.firstChild?.data ?? ""; }
        };
        nodes.push(item);
        return item;
    }
    const context = {
        window: {},
        localStorage: { getItem: key => storage.get(key), setItem: (key, value) => storage.set(key, value) },
        NodeFilter: { SHOW_TEXT: 4 },
        Event: class { constructor(type) { this.type = type; } },
        Option: class { constructor(text, value) { this.text = text; this.value = value; } },
        MutationObserver: class { observe() {} },
        document: {
            documentElement: {}, body: element("body"), head: { querySelector: () => element("title") },
            addEventListener: (name, callback) => events.set(name, callback),
            dispatchEvent: event => events.set(event.type, true),
            createElement: element,
            querySelector: () => null,
            querySelectorAll: () => nodes,
            createTreeWalker: (root, type, filter) => {
                const selected = filter ? [] : texts.slice();
                return { nextNode: () => selected.shift() };
            }
        }
    };
    vm.runInNewContext(source, context);
    events.get("DOMContentLoaded")();
    return { i18n: context.window.imsI18n, document: context.document,
        storage, events, element, picker: nodes.find(node => node.tag === "select") };
}

test("reported captions and chart weekdays are covered in Pashto and Dari", () => {
    const labels = [
        "View all stock alerts →", "Transfer", "Shop fulfillment", "Dashboard",
        "Quantity (pcs)", "Purchase price (AFN/pcs)", "Sale price (AFN/pcs)",
        "Supplier debts", "Customer debtors", "Due Status", "Items Purchased", "Order Id",
        "Not due yet", "Overdue", "Active Batch", "Unlimited",
        "Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat",
        "Breadcrumb", "Dashboard content", "Chart plot"
    ];
    for (const language of ["ps", "fa-AF"]) {
        const { i18n, document } = setup(language);
        assert.equal(document.documentElement.lang, language);
        assert.equal(document.documentElement.dir, "rtl");
        for (const label of labels) assert.notEqual(i18n.translate(label), label, language + ": " + label);
        assert.equal(i18n.translate("Apricot Retail North"), "Apricot Retail North");
    }
    const { i18n } = setup();
    for (const label of labels) assert.equal(i18n.translate(label), label);
});

test("switching updates rendered labels, templates and attributes in place and persists", () => {
    const { i18n, document, storage, events, element, picker } = setup();
    const stockName = element();
    stockName.textContent = "Shop fulfillment";
    const heading = element();
    const total = element();
    const input = element();
    input.setAttribute("placeholder", "Unlimited");
    const template = "Total: {0} · Paid: {1} · Balance: {2} · Cash balance recorded on receipt.";
    const amounts = ["1,300.50 AFN", "300.00 AFN", "1,000.50 AFN"];
    i18n.label(heading, "Dashboard");
    i18n.label(total, template, amounts);
    const switchTo = language => {
        picker.value = language;
        picker.handlers.get("change")();
    };
    for (const language of ["ps", "fa-AF", "en"]) {
        switchTo(language);
        assert.equal(storage.get("inventory-language"), language);
        assert.equal(document.documentElement.dir, language === "en" ? "ltr" : "rtl");
        assert.equal(heading.textContent, i18n.translate("Dashboard"));
        assert.equal(input.getAttribute("placeholder"), i18n.translate("Unlimited"));
        assert.equal(total.textContent, i18n.format(template, amounts));
        for (const amount of amounts) assert.ok(total.textContent.includes(amount));
        assert.equal(stockName.textContent, "Shop fulfillment");
        assert.equal(events.get("ims:languagechange"), true);
    }
    assert.equal(input.getAttribute("placeholder"), "Unlimited");
    assert.equal(total.textContent, "Total: 1,300.50 AFN · Paid: 300.00 AFN · Balance: 1,000.50 AFN · Cash balance recorded on receipt.");
});

test("formatted captions preserve names and amounts and translate UI units separately", () => {
    for (const language of ["ps", "fa-AF"]) {
        const { i18n } = setup(language);
        assert.ok(i18n.format("Total outstanding: {0}", ["2.00 AFN"]).endsWith("2.00 AFN"));
        assert.ok(i18n.format("Receive this order at the warehouse, then transfer stock to {0}.",
            ["Shop fulfillment"]).includes("Shop fulfillment"));
        const packageLabel = i18n.format("{0} per package (optional)", [{ ui: "pcs" }]);
        assert.doesNotMatch(packageLabel, /pcs|package|\{0\}/);
    }
});

test("unknown stored language starts in English left-to-right", () => {
    const { document, picker } = setup("unknown");
    assert.equal(document.documentElement.lang, "en");
    assert.equal(document.documentElement.dir, "ltr");
    assert.equal(picker.value, "en");
});

test("debt item summaries localize only known trailing unit codes", () => {
    for (const [language, pieces, kilos, litres] of [
        ["en", "pcs", "kg", "L"],
        ["ps", "دانه", "کیلوګرام", "لېټر"],
        ["fa-AF", "عدد", "کیلوگرام", "لیتر"]
    ]) {
        const { i18n } = setup(language);
        const cases = [
            ["Big water × 1 pcs", "Big water × 1 " + pieces],
            ["Apple x 4.500 kg", "Apple x 4.500 " + kilos],
            ["L × 2 kg Oil × 0.125 L", "L × 2 kg Oil × 0.125 " + litres],
            ["د مڼې بکس × 1.250 crate", "د مڼې بکس × 1.250 crate"],
            ["Apple × 3 custom kg", "Apple × 3 custom kg"],
            ["pcs", "pcs"]
        ];
        for (const [orderItem, expected] of cases) {
            assert.equal(i18n.format("{0}", [{ orderItem }]), expected);
        }
    }
});

test("bound debt values and structured stock quantities follow the selected language", () => {
    const { i18n, document, picker, element } = setup();
    const debt = element("bdi");
    const stock = element("bdi");
    const unknown = element("bdi");
    i18n.label(debt, "{0}", [{ orderItem: "Apple × 4.5 kg" }]);
    i18n.label(stock, "{0}", [{ quantity: "1,004.500", unit: "pcs" }]);
    i18n.label(unknown, "{0}", [{ quantity: "2.00", unit: "tray" }]);
    for (const [locale, pieces, kilos] of [
        ["ps", "دانه", "کیلوګرام"], ["fa-AF", "عدد", "کیلوگرام"], ["en", "pcs", "kg"]
    ]) {
        picker.value = locale;
        picker.handlers.get("change")();
        assert.equal(document.documentElement.dir, locale === "en" ? "ltr" : "rtl");
        assert.equal(debt.textContent, "Apple × 4.5 " + kilos);
        assert.equal(stock.textContent, "1,004.500 " + pieces);
        assert.equal(unknown.textContent, "2.00 tray");
    }
});
