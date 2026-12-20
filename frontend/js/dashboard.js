const byId = (id) => document.getElementById(id);
const content = byId("content");
const detail = byId("detail");
const titles = {
    overview: "Dashboard",
    products: "Products", inventory: "Warehouse Inventory", sales: "Sales Orders",
    purchase: "Purchase Orders", returns: "Customer Returns", "supplier-returns": "Supplier Returns", shops: "Shops", suppliers: "Suppliers",
    employees: "Employee List", admins: "Administrators", customers: "Customers",
    discounts: "Discounts", profit: "Profit & Loss", damage: "Damaged Products",
    operations: "Daily Operations", notifications: "Notifications",
    batches: "Product Batches", transfers: "Stock Transfers", expenses: "Expenses", payroll: "Payroll"
};
const moneyColumns = new Set([
    "price", "cost", "purchase_price", "sale_price", "unit_price", "subtotal", "total", "paid", "balance", "amount",
    "loss", "damage", "revenue", "cost_of_sold_items", "gross_profit", "total_expenses", "net_profit",
    "net_loss", "net", "gross", "purchases", "unit_cost", "operating_expenses", "expenses"
]);
const administration = ["shops", "employees", "admins", "discounts", "profit", "expenses", "payroll"];
let user;
let activeTab;
let version = 0;
let options;
const filters = { q: "", category: "", period: "day" };
const warehouseFilters = { q: "", category: "", status: "" };
const cart = new Map();

const actionIcons = [
    [/^search$/i, "search"],
    [/^save\b/i, "save"],
    [/^(add|create)\b/i, "add"],
    [/^edit\b/i, "edit"],
    [/^delete\b/i, "delete"],
    [/^(remove|cancel|close)\b/i, "close"],
    [/^(confirm|complete|place order|set as warehouse)\b/i, "check"],
    [/^back\b/i, "back"],
    [/^(view details|review|choose quantity)\b/i, "view"],
    [/^(restock|purchase a new product)\b/i, "stock"],
    [/^buy only\b/i, "cart"],
    [/^mark sent\b/i, "send"],
    [/^(daily|monthly|yearly)$/i, "calendar"]
];

function node(tag, text, className) {
    const element = document.createElement(tag);
    if (text !== undefined) element.textContent = text;
    if (className) element.className = className;
    if (tag === "button" && text && !element.classList.contains("link")) {
        const icon = actionIcons.find(([pattern]) => pattern.test(text));
        if (icon) element.dataset.actionIcon = icon[1];
    }
    if (typeof text === "string" && !element.classList.contains("link")
        && /^(button|h[1-6]|label|p|span|small|strong|summary|th|li|dt)$/.test(tag)) {
        if (element.firstChild) window.imsI18n?.updateText(element.firstChild, text);
    }
    return element;
}

function quantityDisplay(quantity, unit) {
    return { quantity, unit };
}

function plainLabelArgument(value) {
    if (value && typeof value === "object" && "quantity" in value) return value.quantity + " " + value.unit;
    return String(value?.orderItem ?? value?.ui ?? value);
}

function labelText(element, text, ...values) {
    if (window.imsI18n) window.imsI18n.label(element, text, values);
    else element.textContent = text.replace(/\{(\d+)\}/g, (token, index) =>
        index in values ? plainLabelArgument(values[index]) : token);
}

function localizeCaption(text, caption, ...values) {
    if (window.imsI18n) window.imsI18n.updateText(text, caption, values);
    else text.textContent = caption.replace(/\{(\d+)\}/g, (token, index) =>
        index in values ? plainLabelArgument(values[index]) : token);
}

function localizedOption(label, value) {
    const option = new Option(label, value);
    if (option.firstChild) window.imsI18n?.updateText(option.firstChild, label);
    return option;
}

function button(text, action, className, translateLink = false) {
    const element = node("button", text, className);
    if (translateLink) labelText(element, text);
    element.type = "button";
    element.addEventListener("click", async () => {
        element.disabled = true;
        try {
            await action();
        } catch (error) {
            showError(error);
        } finally {
            element.disabled = false;
        }
    });
    return element;
}

function showError(error) {
    if (error.status === 401) {
        location.href = "/";
        return;
    }
    labelText(byId("status"), error.message);
    if (detail.open) labelText(byId("dialogStatus"), error.message);
}

function heading(key) {
    return key.replaceAll("_", " ").replace(/\b\w/g, (letter) => letter.toUpperCase());
}

function display(key, value) {
    if (value == null) return "—";
    if (key === "discount" && activeTab === "discounts") return value + "%";
    if (key === "discount" && activeTab === "notifications") return value + "%";
    if (!moneyColumns.has(key) && key !== "discount") return String(value);
    const amount = String(value);
    return /\sAF[NG]$/.test(amount) ? amount.replace(/AFG$/, "AFN") : amount + " AFN";
}

function table(parent, rows, actions = {}, hidden = []) {
    if (!rows.length) {
        parent.append(node("p", "No records found.", "empty"));
        return;
    }
    const keys = Object.keys(rows[0]).filter((key) => !hidden.includes(key));
    const wrap = node("div", undefined, actions.tableClass ? "table-wrap " + actions.tableClass : "table-wrap");
    if (actions.tableClass) {
        wrap.tabIndex=0;
        wrap.setAttribute("aria-label", actions.tableLabel ?? "Warehouse Inventory. Scroll horizontally to view all columns.");
    }
    const grid = node("table");
    const header = grid.createTHead();
    const head = header.insertRow();
    if (actions.stacked) {
        grid.setAttribute("role", "table");
        header.setAttribute("role", "rowgroup");
        head.setAttribute("role", "row");
    }
    for (const key of keys) head.append(node("th", heading(key)));
    if (actions.addStock) head.append(node("th", "Stock Transfer"));
    if (actions.buttons) head.append(node("th", "Actions"));
    const body = grid.createTBody();
    if (actions.stacked) {
        body.setAttribute("role", "rowgroup");
        for (const column of head.cells) column.setAttribute("role", "columnheader");
    }
    for (const row of rows) {
        const line = body.insertRow();
        if (actions.stacked) line.setAttribute("role", "row");
        for (const key of keys) {
            const cell = line.insertCell();
            if (moneyColumns.has(key) || /^(?:id|order_id|product_id|batch_id|phone|email)$/.test(key)) {
                cell.classList.add("numeric-value");
            }
            if (actions.stacked) cell.dataset.label = heading(key);
            const custom = actions.cell?.(key, row);
            if (custom) cell.append(custom);
            else if (actions.key === key) cell.append(button(display(key, row[key]), () => actions.open(row), "link"));
            else if (Array.isArray(row[key])) {
                row[key].forEach((value, index) => {
                    const status = row.stock_status?.[index];
                    const marked = ["stock_at_shop", "stock_status"].includes(key)
                        && ["Low stock", "Out of stock", "Not sellable"].includes(status);
                    const color = marked ? (status === "Low stock" ? "stock-low" : "stock-warning")
                        : key === "stock_status" && status === "In stock" ? "stock-available" : undefined;
                    const item = node("div");
                    const entry = node(key === "items_purchased" ? "bdi" : "span", undefined,
                        color ? "stock-badge " + color : undefined);
                    if (key === "items_purchased") labelText(entry, "{0}", { orderItem: value });
                    else if (key === "stock_status") labelText(entry, display(key, value));
                    else entry.textContent = display(key, value);
                    item.append(entry);
                    cell.append(item);
                });
            } else {
                const warning = ["quantity", "stock_status"].includes(key)
                    && ["Low stock", "Out of stock"].includes(row.stock_status);
                const color = warning ? "stock-warning"
                    : key === "stock_status" && row.stock_status === "In stock" ? "stock-available" : "";
                if (color) cell.append(node("span", display(key, row[key]), "stock-badge " + color));
                else if (["status", "stock_status", "payment", "payment_status", "due_status", "type", "kind", "unit"].includes(key)
                    || ["maximum_stock", "remaining_capacity", "max_quantity"].includes(key) && row[key] === "Unlimited"
                    || key === "details" && row.type === "Payment") labelText(cell, display(key, row[key]));
                else cell.textContent = display(key, row[key]);
            }
        }
        if (actions.addStock) line.insertCell().append(actions.addStock(row));
        if (actions.buttons) {
            const cell = line.insertCell();
            if (actions.stacked) cell.dataset.label = "Actions";
            cell.append(...actions.buttons(row));
        }
        if (actions.stacked) {
            for (const cell of line.cells) {
                cell.setAttribute("role", "cell");
                const label = node("span", cell.dataset.label, "compact-cell-label");
                label.setAttribute("aria-hidden", "true");
                const value = node("div", undefined, "compact-cell-value");
                value.append(...cell.childNodes);
                cell.append(label, value);
            }
        }
    }
    wrap.append(grid);
    parent.append(wrap);
}

function card(parent, title) {
    const element = node("section", undefined, "card");
    if (title) element.append(node("h2", title));
    parent.append(element);
    return element;
}

function activityTable(parent, entries) {
    const rows = entries.map(({ name, action, created_at, details }) => {
        const audit = details?.match(/^(\w+) (INSERT|UPDATE|DELETE) \| ROW (.+?) \| COLUMNS (.+)$/);
        return {
            name, action, table: audit?.[1], record: audit?.[3], created_at,
            operation: audit?.[2], columns: audit?.[4].split(","), details
        };
    });
    table(parent, rows, {
        buttons: (row) => row.details ? [button("View details", () => {
            const body = openDetail("Activity details");
            table(card(body), [{
                name: row.name, action: row.action, table: row.table, operation: row.operation,
                record: row.record, created_at: row.created_at
            }]);
            const listSection = card(body, row.columns ? "Affected columns" : "Details");
            if (row.columns) {
                const list = node("ul");
                for (const column of row.columns) list.append(node("li", column.trim()));
                listSection.append(list);
            } else {
                listSection.append(node("p", row.details));
            }
        })] : []
    }, ["operation", "columns", "details"]);
}

function sections(parent, result) {
    for (const [title, rows] of Object.entries(result)) {
        table(card(parent, heading(title)), Array.isArray(rows) ? rows : [rows]);
    }
}

function openDetail(title, receipt = false) {
    detail.classList.remove("adjust-stock-dialog");
    const body = byId("detailBody");
    const status = node("p");
    status.id = "dialogStatus";
    status.setAttribute("role", "status");
    body.replaceChildren(node("h2", title), status);
    byId("print").hidden = !receipt;
    if (!detail.open) detail.showModal();
    return body;
}

function choices(rows, key = "name") {
    return rows.map((row) => [row.id, row[key]]);
}

function categoryPicker(placeholder = "Select a category", showIds = false) {
    return { categoryPicker: true, placeholder, showIds };
}

function categorySelect(definition, value) {
    const field = node("select");
    const categories = new Map(options.categories.map(category => [String(category.id), category]));
    const children = new Map();
    for (const category of categories.values()) {
        const parent = category.parent_id == null ? "" : String(category.parent_id);
        if (!children.has(parent)) children.set(parent, []);
        children.get(parent).push(category);
    }

    const label = category => category.name + (definition.showIds ? " (#" + category.id + ")" : "");
    const selected = categories.get(String(value));
    const selectedId = selected ? String(selected.id) : "";
    let parent = children.has(selectedId) && selected ? selectedId : String(selected?.parent_id ?? "");
    function show(selection = "") {
        const current = categories.get(parent);
        const prompt = localizedOption(definition.placeholder, "");
        if (current) labelText(prompt, "Choose under {0}", label(current));
        field.replaceChildren(prompt);
        if (current) {
            const selectCurrent = new Option("", parent);
            labelText(selectCurrent, "Select {0}", label(current));
            field.append(localizedOption("Back", "back"), selectCurrent);
        }
        for (const category of children.get(parent) ?? []) {
            const id = String(category.id);
            const expandable = children.has(id) && id !== selection;
            field.append(new Option(label(category) + (expandable ? " ›" : ""), expandable ? "open:" + id : id));
        }
        field.value = selection;
    }

    field.addEventListener("change", event => {
        const choice = field.value;
        if (choice !== "back" && !choice.startsWith("open:")) return;
        event.stopImmediatePropagation();
        parent = choice === "back" ? String(categories.get(parent)?.parent_id ?? "") : choice.slice(5);
        show();
        if (navigator.userActivation?.isActive) {
            try { field.showPicker?.(); } catch { /* The native selector can be opened again. */ }
        }
    });
    show(selectedId);
    return field;
}


function input(key, definition, value) {
    let field;
    if (definition?.categoryPicker) {
        field = categorySelect(definition, value);
    } else if (Array.isArray(definition)) {
        field = node("select");
        for (const [value, label] of definition) {
            const isRecord = value !== "" && typeof label === "string" && /^\d+$/.test(String(value));
            field.append(isRecord ? new Option(label, value) : localizedOption(label, value));
        }
    } else {
        field = node("input");
        field.type = definition === "money" || definition === "integer" ? "number" : definition;
        if (field.type === "number") {
            field.min = "0";
            field.step = definition === "money" ? "0.01" : "1";
        }
    }
    field.name = key;
    return field;
}

function fieldLabel(key) {
    if (["price", "cost", "amount"].includes(key)) return heading(key) + " (AFG)";
    if (key === "discount") return "Discount (%)";
    if (key === "monthly_salary") return "Monthly Salary (AFN)";
    return heading(key.replace(/_id$/, ""));
}

function form(parent, title, definitions, submit, values = {}, optional = [], extra) {
    const box = card(parent, title);
    const element = node("form");
    for (const [key, definition] of Object.entries(definitions)) {
        const label = node("label", fieldLabel(key));
        const field = input(key, definition, values[key]);
        if (!definition?.categoryPicker && values[key] != null) field.value = definition === "date" ? String(values[key]).slice(0, 10) : values[key];
        field.required = !optional.includes(key);
        if (key === "password" || key === "confirm_password") field.autocomplete = "new-password";
        label.append(field);
        element.append(label);
    }
    if (extra) extra(element);
    const save = node("button", "Save", "primary");
    save.type = "submit";
    const feedback = node("p", "", "wide");
    feedback.setAttribute("role", "status");
    element.append(save, feedback);
    element.addEventListener("submit", async (event) => {
        event.preventDefault();
        save.disabled = true;
        feedback.textContent = "";
        try {
            await submit(Object.fromEntries(new FormData(element)), element);
        } catch (error) {
            labelText(feedback, error.message);
            showError(error);
        } finally {
            save.disabled = false;
        }
    });
    box.append(element);
    return element;
}

async function mutate(path, data, refresh = true) {
    const result = await request(path, data);
    if (refresh) {
        if (detail.open) detail.close();
        await load(activeTab);
        labelText(byId("status"), result.loss != null ? "Recorded loss: {0}" : (result.message || "Saved."), result.loss + " AFG");
    }
    return result;
}

const accountFields = { name: "text", username: "text", email: "email", phone: "tel", address: "text", password: "password", confirm_password: "password" };
const accountEdit = { name: "text", email: "email", phone: "tel", address: "text" };

function search(parent, placeholder) {
    const row = node("div", undefined, "toolbar");
    const field = node("input");
    field.type = "search";
    field.value = filters.q;
    field.placeholder = placeholder;
    field.setAttribute("aria-label", placeholder);
    const run = () => {
        filters.q = field.value;
        return load(activeTab);
    };
    field.addEventListener("keydown", (event) => {
        if (event.key === "Enter") run();
    });
    row.append(field, button("Search", run));
    parent.append(row);
}

async function accounts(tab, rows) {
    if (user.role === "CUSTOMER") {
        form(content, "My profile", { ...accountEdit, password: "password" }, (data) => mutate("customers/edit", data), rows[0], ["password"]);
        return;
    }
    const staff = tab !== "customers";
    const salaryFields = staff ? { monthly_salary: "money" } : {};
    const salaryCell = (key, row) => key === "monthly_salary"
        ? node("span", row.monthly_salary == null ? "Not set" : Number(row.monthly_salary).toLocaleString("en") + " AFN")
        : null;
    const box = card(content);
    search(box, "Search by name");
    const preview = async (row) => {
        const result = await request(tab + "/detail?id=" + row.id);
        if (staff && !Object.hasOwn(result, "monthly_salary")) {
            throw new Error("Restart the Java server with START.bat and open its printed address to view or edit salaries.");
        }
        const body = openDetail(result.name);
        table(card(body), [result], { cell: salaryCell }, ["parent_id"]);
        if (tab === "customers") {
            const history = await request("customers/history?id=" + row.id);
            sections(body, history);
            reportActions(body, "Customer purchase history " + result.name, history);
        }
        if (tab === "admins" && row.can_change_root_password) {
            const passwordForm = form(body, "Change root password", {
                current_password: "password", password: "password", confirm_password: "password"
            }, (data) => mutate("admins/change-root-password", data));
            passwordForm.elements.current_password.autocomplete = "current-password";
            form(body, "Set monthly salary", salaryFields,
                data => mutate("admins/set-root-salary", { ...data, id: row.id }), result);
        }
        if (user.role === "ADMIN" && (tab !== "admins" || row.can_manage)) {
            form(body, "Edit account", { ...accountEdit, ...salaryFields }, (data) => mutate(tab + "/edit", { ...data, id: row.id }), result,
                ["email", "phone", "address", "monthly_salary"]);
            form(body, "Reset password", { password: "password", confirm_password: "password" },
                (data) => mutate(tab + "/reset-password", { ...data, id: row.id }));
        }
    };
    table(box, rows, {
        key: "name", open: preview, cell: salaryCell,
        buttons: user.role === "ADMIN" ? (row) => tab === "admins" && !row.can_manage ? [] : [button("Delete", async () => {
            if (confirm("Disable " + row.name + "'s account?")) await mutate(tab + "/delete", { id: row.id });
        })] : undefined
    }, ["id", "password", "can_manage", "can_change_root_password"]);
    if (user.role === "ADMIN") form(content, "Add account", { ...accountFields, ...salaryFields }, (data) => mutate(tab + "/add", data),
        {}, ["email", "phone", "address"]);
}

function productFilters(parent) {
    const bar = node("form", undefined, "product-filters");
    const query = input("q", "search");
    query.value = filters.q;
    query.placeholder = "Search products";
    query.setAttribute("aria-label", "Search products");

    const addFilter = (name, label, values) => {
        const fieldLabel = node("label", label);
        const select = input(name, values, filters[name]);
        if (!values.categoryPicker) select.value = String(filters[name] ?? "");
        select.addEventListener("change", () => bar.requestSubmit());
        fieldLabel.append(select);
        bar.append(fieldLabel);
    };

    const searchButton = node("button", "Search");
    searchButton.type = "submit";
    const searchGroup = node("div", undefined, "product-search");
    searchGroup.append(query, searchButton);
    bar.append(searchGroup);
    addFilter("category", "Category", categoryPicker("All categories"));
    addFilter("shop", "Shop", [["", "All shops"],
        ...choices(options.shops.filter(shop => Number(shop.warehouse) === 0))]);
    if (user.role !== "CUSTOMER") addFilter("stockStatus", "Status", [
        ["", "All statuses"], ["In stock", "In stock"], ["Low stock", "Low stock"],
        ["Out of stock", "Out of stock"], ["Not sellable", "Not sellable"]
    ]);
    bar.addEventListener("submit", event => {
        event.preventDefault();
        Object.assign(filters, Object.fromEntries(new FormData(bar)));
        load("products");
    });
    parent.append(bar);
}

function stockLocationStatus(location) {
    const quantity = Number(location.quantity);
    if (quantity === 0) return "Out of stock";
    if (Number(location.sellable_quantity) === 0) return "Not sellable";
    return location.alarm != null && quantity <= Number(location.alarm) ? "Low stock" : "In stock";
}

function productStockRows(records, stocks, shopId, includeWarehouse = false) {
    const byProduct = new Map();
    for (const stock of stocks) {
        const id = String(stock.product_id);
        if (!byProduct.has(id)) byProduct.set(id, []);
        byProduct.get(id).push(stock);
    }
    const currency = new Intl.NumberFormat("en", { maximumFractionDigits: 2 });
    return records.flatMap(product => {
        const warehouseStock = byProduct.get(String(product.id)) ?? [];
        const hasWarehouseStock = warehouseStock.some(location =>
            Number(location.warehouse) === 1 && Number(location.quantity) > 0);
        const hasRetailStock = warehouseStock.some(location =>
            Number(location.warehouse) === 0 && Number(location.quantity) > 0);
        if (!includeWarehouse && hasWarehouseStock && !hasRetailStock) return [];
        const stockLocations = warehouseStock.filter(location => (includeWarehouse || Number(location.warehouse) === 0)
            && (!shopId || String(location.shop_id) === String(shopId)));
        if (shopId && !stockLocations.length) return [];
        const inventoryLocations = stockLocations;
        const inventoryQuantity = inventoryLocations.reduce((sum, location) => sum + Number(location.quantity), 0);
        const prices = stockLocations.flatMap(location =>
            [location.minimum_sale_price, location.maximum_sale_price].filter(price => price != null).map(Number));
        if (!prices.length) prices.push(Number(product.price));
        const minimum = Math.min(...prices);
        const maximum = Math.max(...prices);
        return [{
            id: product.id,
            product: product.name,
            category: product.category,
            unit: product.unit ?? "pcs",
            supplier: product.supplier,
            purchase_cost: currency.format(Number(product.cost)) + " AFN",
            sale_price: currency.format(minimum) + (minimum === maximum ? "" : "–" + currency.format(maximum)) + " AFN",
            stock: stockLocations.reduce((total, location) => total + Number(location.quantity), 0),
            total_inventory: inventoryQuantity,
            sellable: stockLocations.reduce((total, location) => total + Number(location.sellable_quantity), 0),
            shop: stockLocations.map(location => location.shop),
            stock_at_shop: stockLocations.map(location => location.quantity),
            sellable_at_shop: stockLocations.map(location => location.sellable_quantity),
            alarm_at_shop: stockLocations.map(location => location.alarm ?? "Not set"),
            stock_status: stockLocations.map(stockLocationStatus),
            maximum_quantity: stockLocations.map(location => location.max_quantity ?? "Not set"),
            item: { ...product, warehouse_stock: warehouseStock, stock_locations: stockLocations }
        }];
    });
}

function addStockButton(row) {
    return button("Restock", async () => {
        const current = await request("inventory/list");
        const shops = options.shops;
        const byLocation = new Map(current.filter(stock => String(stock.product_id) === String(row.id))
            .map(stock => [String(stock.shop_id), stock]));
        const amountAt = shop => Number(byLocation.get(String(shop))?.quantity ?? 0);
        const unit = row.unit ?? "pcs";
        const amountLabel = amount => Number(amount).toLocaleString("en", { maximumFractionDigits: 3 }) + " " + unit;
        const total = shops.reduce((sum, shop) => sum + amountAt(shop.id), 0);
        const body = openDetail("Adjust Stock");
        detail.classList.add("adjust-stock-dialog");
        const product = card(body, row.name);
        product.classList.add("adjust-product");
        product.append(node("p", "Product ID " + row.id + " · " + row.category + " · " + unit));
        const stockTotals = node("div", undefined, "adjust-totals");
        product.append(stockTotals);
        const adjustmentTypes = node("fieldset", undefined, "adjust-types");
        adjustmentTypes.append(node("legend", "Adjustment Type"));
        body.append(adjustmentTypes);

        const layout = node("div", undefined, "stock-management");
        const controls = node("div");
        const preview = card(layout, "Stock Preview");
        layout.prepend(controls);
        body.append(layout);
        const methods = [["warehouse", "From Warehouse"], ["shop", "From Another Shop"], ["purchase", "New Purchase"]];
        if (user.role === "ADMIN") methods.push(["reduce", "Reduce Stock"]);
        const destination = shops.find(shop => String(shop.id) === String(filters.shop))
            ?? shops.find(shop => row.stock_locations.some(stock => String(stock.shop_id) === String(shop.id)))
            ?? shops.find(shop => Number(shop.warehouse) === 0) ?? shops[0];

        const submitTransfer = transactionSubmit("transfers/add");
        const editor = form(controls, "Stock Movement", {
            target_shop: choices(shops),
            method: methods,
            quantity: "integer",
            reason: "text",
            notes: "text"
        }, async data => {
            const target = data.target_shop;
            const selected = data.method ?? adjustment;
            if (selected === "purchase") {
                detail.close();
                await load("purchase", row.id, target);
                return;
            }
            if (selected === "reduce") {
                if (!confirm("Approve this stock correction for " + row.name + "?")) return;
                await mutate("inventory/correct-stock", {
                    shop_id: target, product_id: row.id, expected_stock: amountAt(target),
                    quantity: data.quantity, mode: selected, reason: data.reason, confirmed: "1"
                });
                return;
            }
            await submitTransfer({
                shop_id: selected.slice("location:".length),
                target_shop: target, product_id: row.id,
                quantity: data.quantity, reason: data.reason ?? "", notes: data.notes
            }, false);
            detail.close();
            await load("transfers");
            labelText(byId("status"), "Transfer saved. Select Complete transfer to move the stock.");
        }, { target_shop: destination?.id }, ["notes"]);
        const { target_shop: target, method, quantity, reason, notes } = editor.elements;
        localizeCaption(target.closest("label").firstChild, "Destination");
        localizeCaption(method.closest("label").firstChild, "Stock source or correction");
        reason.maxLength = 120;
        notes.maxLength = 400;
        const submit = editor.querySelector('button[type="submit"]');
        const availability = node("p", "", "stock-availability");
        let adjustment = "add";

        const showField = (field, show) => {
            field.disabled = !show;
            field.closest("label").style.display = show ? "" : "none";
        };
        const update = () => {
            const correctionMode = adjustment === "reduce";
            const adding = adjustment === "add";
            const sourceMethods = correctionMode ? methods.filter(([key]) => key === adjustment) : [
                ...shops.filter(shop => String(shop.id) !== target.value).map(shop => [
                    "location:" + shop.id,
                    (Number(shop.warehouse) === 1 ? "Warehouse" : "Shop") + " · " +
                        shop.name + " · " + amountLabel(amountAt(shop.id))
                ]),
                ...(adding ? [["purchase", "New Purchase"]] : [])
            ];
            localizeCaption(method.closest("label").firstChild, "Stock Source");
            const selectedMethod = method.value;
            method.replaceChildren(...sourceMethods.map(([key, label]) => new Option(label, key)));
            if (sourceMethods.some(([key]) => key === selectedMethod)) method.value = selectedMethod;
            showField(method, !correctionMode);
            const purchase = method.value === "purchase";
            const correction = method.value === "reduce";
            const transfer = !purchase && !correction;
            const sourceId = method.value.startsWith("location:") ? method.value.slice("location:".length) : "";
            showField(quantity, !purchase);
            showField(reason, correction);
            showField(notes, transfer);
            quantityUnit(quantity, unit);
            localizeCaption(quantity.closest("label").firstChild, (transfer ? "Transfer Quantity" : "Quantity") + " (" + unit + ")");
            const sourceStock = amountAt(sourceId);
            const targetStock = amountAt(target.value);
            const count = Number(quantity.value);
            const warehouseTotal = shops.filter(shop => Number(shop.warehouse) === 1)
                .reduce((sum, shop) => sum + amountAt(shop.id), 0);
            const targetName = shops.find(shop => String(shop.id) === target.value)?.name ?? "Destination";
            stockTotals.replaceChildren();
            for (const [label, value] of [
                ["Total Stock", total], ["Warehouse", warehouseTotal], [targetName, targetStock]
            ]) {
                const metric = node("div");
                const text = node("span");
                text.append(node("small", label), node("strong", amountLabel(value)));
                metric.append(text);
                stockTotals.append(metric);
            }
            const maxStock = byLocation.get(target.value)?.max_quantity;
            const reduction = count;
            let error = "";
            if (transfer && !sourceId) error = "Choose a source location.";
            else if (transfer && sourceStock <= 0) error = "No stock is available at this source.";
            else if (transfer && count > sourceStock) error = "Quantity exceeds available source stock.";
            else if (transfer && maxStock != null && targetStock + count > Number(maxStock))
                error = "Only " + amountLabel(Math.max(0, Number(maxStock) - targetStock)) + " can be transferred to this location.";
            else if (correction && quantity.value && (reduction <= 0 || reduction > targetStock))
                error = "Use a transfer or purchase for increases. A correction must reduce the recorded stock.";
            quantity.setCustomValidity(error);
            submit.disabled = Boolean(error);
            labelText(submit, purchase ? "Create Purchase Order" : correction ? "Confirm correction" : "Update Stock");
            availability.textContent = error || (transfer ? "Available at source: " + amountLabel(sourceStock)
                : purchase ? "Stock is added when the purchase order is received."
                : "Current stock: " + amountLabel(targetStock));
            availability.classList.toggle("stock-warning", Boolean(error));
            preview.replaceChildren(node("h2", "Stock Preview"));

            const valid = !error && !purchase && quantity.value && quantity.validity.valid && target.value;
            const change = valid ? (transfer ? count : -reduction) : 0;
            const nameOf = id => shops.find(shop => String(shop.id) === id)?.name ?? "—";
            const delta = value => value === 0 ? "—" : (value > 0 ? "+" : "") + amountLabel(value);
            const previewRows = [];
            if (transfer && sourceId) previewRows.push({
                location: nameOf(sourceId), current_stock: amountLabel(sourceStock),
                change: delta(-change), new_stock: amountLabel(sourceStock - change)
            });
            previewRows.push({ location: nameOf(target.value), current_stock: amountLabel(targetStock),
                change: delta(change), new_stock: amountLabel(targetStock + change) });
            previewRows.push({ location: "Total Stock", current_stock: amountLabel(total),
                change: delta(transfer || purchase ? 0 : change), new_stock: amountLabel(transfer || purchase ? total : total + change) });
            table(preview, previewRows, { cell: (key, entry) => {
                if (key !== "change" || entry.change === "—") return null;
                return node("strong", entry.change, entry.change.startsWith("+") ? "stock-delta-up" : "stock-delta-down");
            } });
            preview.append(availability);
        };
        const types = [["add", "Add Stock"], ["reduce", "Reduce Stock"], ["transfer", "Transfer Stock"]];
        for (const [value, title] of types) {
            if (value === "reduce" && user.role !== "ADMIN") continue;
            const label = node("label");
            const radio = input("adjustment_type", "radio");
            radio.value = value;
            radio.checked = value === adjustment;
            radio.addEventListener("change", () => {
                adjustment = value;
                update();
            });
            label.prepend(radio);
            label.append(node("strong", title));
            adjustmentTypes.append(label);
        }
        const footer = node("div", undefined, "adjust-footer wide");
        const cancel = button("Cancel", () => detail.close());
        footer.append(cancel, submit);
        editor.append(footer);
        editor.addEventListener("input", update);
        editor.addEventListener("change", update);
        update();
    }, "add-stock-button");
}

function quantityAtLocations(locations, warehouse) {
    return locations.filter(location => (Number(location.warehouse) === 1) === warehouse)
        .reduce((sum, location) => sum + Number(location.quantity), 0);
}

function batchTable(parent,batches,columns = batch => batch) {
    const filters = node("div", undefined, "toolbar");
    const results = node("div");
    parent.append(filters,results);
    const inStock = batches.filter(batch => Number(batch.quantity)>0);
    const depleted = batches.filter(batch => Number(batch.quantity)===0);
    const tabs = [["In Stock",inStock],["Depleted",depleted],["All Batches",batches]];
    const buttons = tabs.map(([label,list]) => button(label + " (" + list.length + ")",() => show(list)));
    function show(list) {
        buttons.forEach((control,index) => control.classList.toggle("primary",tabs[index][1] === list));
        results.replaceChildren();
        table(results,list.map(batch => ({
            ...columns(batch), batch_status: Number(batch.quantity)>0 ? "In Stock" : "Depleted"
        })),{},["shop_id","warehouse","sale_eligible"]);
    }
    filters.append(...buttons);
    show(inStock);
}


function inventoryMetrics(parent, values) {
    const grid = node("div", undefined, "cards product-metrics");
    for (const [label, value, trend, trendLabel = "Revenue change from the preceding day"] of values) {
        const tile = card(grid);
        const metric = node("div", undefined, "product-metric-label");
        const amount = node("strong");
        if (Array.isArray(value)) {
            amount.classList.add("metric-units");
            for (const unitTotal of value) {
                const entry = node("bdi");
                labelText(entry, "{0}", unitTotal);
                amount.append(entry);
            }
        } else if (value && typeof value === "object" && "quantity" in value) {
            const entry = node("bdi");
            labelText(entry, "{0}", value);
            amount.append(entry);
        } else {
            amount.textContent = String(value);
        }
        const icon = node("span", undefined, "metric-icon");
        icon.setAttribute("aria-hidden", "true");
        const copy = node("div", undefined, "metric-copy");
        const valueGroup = node("div", undefined, "metric-values");
        valueGroup.append(amount);
        copy.append(node("span", label), valueGroup);
        metric.append(icon, copy);
        if (Number.isFinite(trend)) {
            const direction = trend < 0 ? "down" : "up";
            const badge = node("span", (trend < 0 ? "−" : "+") + Math.abs(trend).toLocaleString("en", { maximumFractionDigits: 1 }) + "%", "metric-trend " + direction);
            badge.title = trendLabel;
            badge.setAttribute("aria-label", badge.textContent + " · " + trendLabel);
            valueGroup.append(badge);
        }
        tile.append(metric);
    }
    parent.append(grid);
}

function productAvailability(row) {
    if (!row.stock) return "Out of stock";
    if (!row.sellable) return "Not sellable";
    return row.stock_status.includes("Low stock") ? "Low stock" : "In stock";
}

function positionProductActions(menu, trigger) {
    const bounds = trigger.getBoundingClientRect();
    const { clientWidth: width, clientHeight: height } = document.documentElement;
    if (bounds.bottom <= 0 || bounds.top >= height || bounds.right <= 0 || bounds.left >= width) {
        menu.hidePopover();
        return;
    }

    const edge = 8;
    const gap = 6;
    const below = height - bounds.bottom - gap - edge;
    const above = bounds.top - gap - edge;
    // Measure natural height up to the viewport limit before choosing a side.
    menu.style.maxHeight = "";
    const openBelow = menu.offsetHeight <= below || below >= above;
    menu.style.maxHeight = Math.max(0, openBelow ? below : above) + "px";
    const left = Math.max(edge, Math.min(bounds.right - menu.offsetWidth, width - menu.offsetWidth - edge));
    const top = openBelow ? bounds.bottom + gap : bounds.top - gap - menu.offsetHeight;
    menu.style.left = left + "px";
    menu.style.top = Math.max(edge, top) + "px";
    menu.dataset.positioned = "";
}

function updateOpenProductActions(event) {
    const menu = document.querySelector(".product-flyout:popover-open");
    if (!menu || event.target instanceof Node && menu.contains(event.target)) return;
    const trigger = document.getElementById(menu.id + "-trigger");
    if (trigger) positionProductActions(menu, trigger);
}

window.addEventListener("resize", updateOpenProductActions);
document.addEventListener("scroll", updateOpenProductActions, true);
document.addEventListener("ims:languagechange", updateOpenProductActions);

function products(rows, summaryRows = rows) {
    if (user.role !== "CUSTOMER") {
        const byUnit = new Map();
        for (const row of summaryRows) byUnit.set(row.unit, (byUnit.get(row.unit) ?? 0) + row.stock);
        const shopStock = [...byUnit].filter(([, value]) => value > 0)
            .map(([unit, value]) => quantityDisplay(value.toLocaleString("en", { maximumFractionDigits: 3 }), unit));
        inventoryMetrics(content, [
            ["Total Products", summaryRows.length], ["Shop Stock", shopStock.length ? shopStock : "0"],
            ["Low Stock (Shops)", summaryRows.filter(row => productAvailability(row) === "Low stock").length],
            ["Out of Stock", summaryRows.filter(row => productAvailability(row) === "Out of stock").length]
        ]);
    }
    const box = card(content);
    productFilters(box);
    if (user.role !== "CUSTOMER") box.classList.add("product-list");
    if (user.role === "CUSTOMER") {
        table(box, rows, { buttons: row => [button("Choose quantity", () => openCustomerPurchase(row))] },
            ["id", "active_quantity"]);
        return;
    }

    async function openProduct(row, initialView = "Batches") {
        const item = row.item;
        const requestVersion = version;
        const query = new URLSearchParams({ product_id:item.id });
        const [batches,locationDetails] = await Promise.all([
            request("batches/list?" + query),request("inventory/detail?" + query)
        ]);
        if (requestVersion !== version) return;

        content.replaceChildren();
        document.body.classList.add("showing-product");
        labelText(byId("title"), "Product Details");
        const currentPage = byId("page-context").querySelector("[aria-current]");
        if (currentPage) labelText(currentPage, "Product Details");

        const header = card(content);
        header.append(button("Back to Products", () => load("products")), node("h2", item.name),
            node("p", "Category: " + row.category + " · Unit: " + row.unit + " · " + row.status));
        const locations = item.warehouse_stock;
        const warehouse = quantityAtLocations(locations, true);
        const shops = quantityAtLocations(locations, false);
        inventoryMetrics(content, [["Warehouse", warehouse], ["Shops", shops], ["Total Inventory", warehouse + shops]]
            .map(([label, value]) => [label, quantityDisplay(value.toLocaleString("en", { maximumFractionDigits: 3 }), row.unit)]));

        const detailCard = card(content);
        const navigation = node("div", undefined, "toolbar");
        const body = node("div");
        detailCard.append(navigation, body);
        const views = {
            Batches: () => batchTable(body,batches,batch => ({
                batch_id: batch.batch_id, supplier: batch.supplier, shop: batch.shop,
                quantity: batch.quantity, unit: batch.unit, expiry_date: batch.expiry_date
            })),
            Locations: () => table(body, locationDetails.map(location => ({
                location:location.location, location_type:Number(location.warehouse)===1 ? "Warehouse" : "Shop",
                current_stock:location.current_stock, sellable_quantity:location.sellable_quantity,
                low_stock_alarm:location.low_stock_alarm ?? "Not set",
                maximum_stock:location.maximum_stock ?? "Unlimited",
                remaining_capacity:location.remaining_capacity ?? "Unlimited",
                stock_status:location.stock_status, shop_id:location.shop_id
            })), user.role === "ADMIN" ? {
                buttons: location => [button("Edit",() => {
                    const modal = openDetail(item.name + " · " + location.location);
                    const values = locationDetails.find(row => row.shop_id === location.shop_id);
                    form(modal,"Stock Limits",{ low_stock_alarm:"integer", maximum_stock:"integer" },async data => {
                        if (data.maximum_stock!=="" && Number(data.maximum_stock)<Number(values.current_stock)) {
                            const amount=values.current_stock + " " + values.unit;
                            throw new Error("Maximum Stock cannot be less than Current Stock. Current Stock is "
                                + amount + ". Enter a maximum quantity of at least " + amount + ".");
                        }
                        if (data.maximum_stock !== "" && data.low_stock_alarm !== ""
                            && Number(data.low_stock_alarm)>Number(data.maximum_stock))
                            throw new Error("Low Stock Alarm cannot exceed Maximum Stock.");
                        await mutate("inventory/location-limits",{
                            ...data,product_id:item.id,shop_id:location.shop_id
                        },false);
                        detail.close();
                        await openProduct(row,"Locations");
                    },values,["low_stock_alarm","maximum_stock"],element => {
                        for (const key of ["low_stock_alarm","maximum_stock"]) {
                            quantityUnit(element.elements[key],item.unit);
                            element.elements[key].min = key==="maximum_stock" ? element.elements[key].step : 0;
                        }
                        const maximum=element.elements.maximum_stock;
                        maximum.placeholder="Unlimited";
                        maximum.addEventListener("input",() => {
                            const amount=values.current_stock + " " + values.unit;
                            maximum.setCustomValidity(maximum.value!=="" && Number(maximum.value)<Number(values.current_stock)
                                ? "Maximum Stock cannot be less than Current Stock. Current Stock is " + amount
                                    + ". Enter a maximum quantity of at least " + amount + "." : "");
                        });
                    });
                })]
            } : {},["shop_id","warehouse","unit"]),
            Pricing: () => {
                const activeLocations = new Set();
                const entries = batches.filter(batch => Number(batch.quantity)>0).map(batch => {
                    const eligible = Number(batch.warehouse)===1 || Number(batch.sale_eligible)===1;
                    let status = eligible ? "Waiting" : "Expired";
                    if (eligible && !activeLocations.has(batch.shop_id)) {
                        activeLocations.add(batch.shop_id);
                        status = "Active";
                    }
                    return {
                        batch_id:batch.batch_id, location:batch.shop, supplier:batch.supplier,
                        qty:batch.quantity, purchase_price:batch.unit_cost, sale_price:batch.sale_price, status
                    };
                });
                table(body,entries,user.role === "ADMIN" ? {
                    buttons: batch => [button("Edit sale price",() => {
                        const modal=openDetail("Batch #" + batch.batch_id + " · " + batch.location);
                        form(modal,"Change Sale Price",{ sale_price:"money" },async data => {
                            await mutate("batches/sale-price",{ id:batch.batch_id,...data },false);
                            detail.close();
                            await openProduct(row,"Pricing");
                        },batch,[],element => { element.elements.sale_price.min=batch.purchase_price; });
                    })]
                } : {});
            },
            Settings: () => {
                table(body,[
                    { setting:"Product Name",value:item.name },
                    { setting:"Category",value:row.category },
                    { setting:"Base Unit",value:row.unit },
                    { setting:"Product Status",value:"Active" }
                ]);
                if (user.role !== "ADMIN") return;
                form(body,"Edit product",{ name:"text",category_id:categoryPicker() },async data => {
                    await mutate("products/edit",{ ...data,id:item.id },false);
                    await load("products");
                },item);
                if (item.unit === "pcs") {
                    const correction=form(body,"Correct base unit",{
                        unit:[["","Select correct unit"],["kg","kg"],["L","L"]]
                    },async ({unit}) => {
                        if (confirm("Were all quantities and per-unit prices for " + item.name + " already recorded in " + unit + "?"))
                            await mutate("products/correct-unit",{ id:item.id,unit,confirmed:1 });
                    });
                    const correct = correction.querySelector('button[type="submit"]');
                    labelText(correct, "Correct unit");
                    correct.dataset.actionIcon = "edit";
                }
            }

        };
        const show = (label) => {
            for (const tab of navigation.children) tab.classList.toggle("primary", tab.dataset.productView === label);
            body.replaceChildren();
            views[label]();
        };
        for (const label of Object.keys(views)) {
            const view = button(label, () => show(label));
            view.dataset.productView = label;
            navigation.append(view);
        }
        show(initialView);
    }

    const visible = rows.map(row => ({
        product: row.product, category: row.category, unit: row.unit, shop: row.shop.join(" · "),
        purchase_cost: row.purchase_cost, sale_price: row.sale_price,
        shop_stock: quantityAtLocations(row.item.stock_locations, false),
        warehouse_stock: quantityAtLocations(row.item.warehouse_stock, true),
        status: productAvailability(row), item: row.item
    })).filter(row => !filters.stockStatus || row.status === filters.stockStatus);
    let actionMenuCount = 0;
    table(box, visible, {
        tableClass: "product-table",
        tableLabel: "Products and stock by location",
        stacked: true,
        cell: (key, row) => {
            if (key === "product") {
                const label = node("div", undefined, "product-table-item");
                label.append(button(row.product, () => openProduct(row), "link"), node("small", "Product ID " + row.item.id));
                return label;
            }
            if (key === "status") {
                return node("span", row.status, "stock-badge " + (row.status === "In stock" ? "stock-available" : row.status === "Low stock" ? "stock-low" : "stock-warning"));
            }
            return null;
        },
        buttons: row => {
            const { item } = row;
            const actions = [addStockButton(item)];
            if (user.role !== "ADMIN") return actions;
            const menu = node("div", undefined, "product-flyout");
            menu.id = "product-actions-" + ++actionMenuCount;
            menu.setAttribute("popover", "auto");
            menu.setAttribute("role", "group");
            menu.setAttribute("aria-labelledby", menu.id + "-label");
            const title = node("strong", undefined, "product-flyout-title");
            title.textContent = item.name;
            title.id = menu.id + "-label";
            menu.append(title);

            const toggle = node("button", undefined, "product-more");
            toggle.dataset.actionIcon = "more";
            toggle.type = "button";
            toggle.id = menu.id + "-trigger";
            toggle.setAttribute("popovertarget", menu.id);
            toggle.setAttribute("aria-label", "More actions for " + item.name);
            menu.addEventListener("beforetoggle", event => {
                if (event.newState === "closed") delete menu.dataset.positioned;
            });
            menu.addEventListener("toggle", () => {
                if (!menu.matches(":popover-open")) return;
                positionProductActions(menu, toggle);
                if (menu.hasAttribute("data-positioned")) menu.querySelector("button").focus({ preventScroll: true });
            });
            menu.append(button("Edit product", async () => {
                menu.hidePopover();
                await openProduct(row, "Settings");
            }), button("Delete product", async () => {
                if (confirm("Delete " + item.name + " from the product catalog?"))
                    await mutate("products/delete", { id: item.id });
            }));
            for (const stock of item.stock_locations) {
                menu.append(button("Delete stock at " + stock.shop, async () => {
                    if (Number(stock.quantity) !== 0)
                        throw new Error("Stock must be zero at " + stock.shop + " before deleting its record.");
                    if (confirm("Delete " + item.name + " stock at " + stock.shop + "?"))
                        await mutate("inventory/delete", { shop_id: stock.shop_id, product_id: item.id });
                }));
            }
            return [...actions, toggle, menu];
        }
    }, ["item"]);
}

function updateCartLabel() {
    const label = document.querySelector('[data-tab="cart"]');
    if (label) labelText(label, "Cart (" + cart.size + ")");
}

function roundCartQuantity(quantity) {
    return Math.round(quantity * 1000) / 1000;
}

function cartQuantityAction(row, label, available, apply) {
    const controls = node("div", undefined, "actions");
    const field = input("quantity", "integer");
    const unit = row.unit ?? "pcs";
    quantityUnit(field, unit);
    field.required = true;
    field.style.inlineSize = "7rem";
    field.setAttribute("aria-label", label + " quantity for " + row.name + " (" + unit + ")");
    field.value = Math.min(1, available());
    const action = button(label, async () => {
        const limit = available();
        if (limit <= 0) throw new Error("No quantity available for this action.");
        field.max = limit;
        if (field.reportValidity()) await apply(field.valueAsNumber);
    });
    field.addEventListener("keydown", event => {
        if (event.key === "Enter") {
            event.preventDefault();
            action.click();
        }
    });
    controls.append(field, action);
    return controls;
}

function priceAcceptance(text, action) {
    const label = node("label");
    const check = node("input");
    check.type = "checkbox";
    action.disabled = true;
    check.addEventListener("change", () => { action.disabled = !check.checked; });
    label.append(check, document.createTextNode(" " + text));
    return label;
}

function openCustomerPurchase(row) {

    const body = openDetail(row.name);
    const available = node("p");
    labelText(available, "{0} available", quantityDisplay(row.quantity, row.unit));
    const category = node("p");
    category.textContent = row.category;
    body.append(category, node("p", "Starting price: " + display("price", row.price)), available);
    const field = input("quantity", "integer");
    quantityUnit(field, row.unit);
    field.max = row.quantity;
    field.value = cart.get(row.id)?.count ?? field.min;
    const label = node("label", "Required Quantity");
    label.append(field);
    const preview = node("div");
    body.append(label, preview);
    let revision = 0;
    let pending;

    async function refresh() {
        const current = ++revision;
        preview.replaceChildren();
        if (!field.value || !field.checkValidity()) return;
        const count = Number(field.value);
        try {
            const { products } = await request("sales/quote-cart", { items: row.id + "," + count });
            if (current !== revision || !preview.isConnected) return;
            const [quote] = products;
            preview.append(node("p", "Total Price · " + display("subtotal", quote.subtotal)));
            const add = button("Add to cart", () => {
                cart.set(row.id, { ...row, count, quote: quote.quote });
                updateCartLabel();
                detail.close();
                labelText(byId("status"), "{0} added to cart.", quantityDisplay(count, row.unit));
            }, "primary");
            if (quote.prices.length > 1) {
                const notice = card(preview, "Price Difference Notice");
                table(notice, quote.prices);
                notice.append(priceAcceptance("I accept the different prices.", add));
                notice.append(button("Buy only " + row.active_quantity + " at " + display("price", row.price), () => {
                    field.value = row.active_quantity;
                    return refresh();
                }));
            } else if (Number(quote.prices[0].unit_price) !== Number(row.price)) {
                preview.append(priceAcceptance("I accept the updated price.", add));
            }
            preview.append(add);
        } catch (error) {
            if (current === revision && preview.isConnected) preview.append(node("p", error.message));
        }
    }

    field.addEventListener("input", () => {
        revision++;
        clearTimeout(pending);
        preview.replaceChildren();
        pending = setTimeout(refresh, 180);
    });
    return refresh();
}


async function renderCart() {
    const box = card(content, "Shopping Cart");
    const items = [...cart.values()];
    const fields = new Map();
    const invalid = new Set();
    const summary = node("div");
    let revision = 0;
    let timer;

    function queueQuote() {
        revision++;
        clearTimeout(timer);
        summary.replaceChildren();
        timer = setTimeout(() => refreshQuote(), 180);
    }

    table(box, items.map(row => ({ id: row.id, name: row.name, quantity: row.count, unit: row.unit ?? "pcs" })), {
        cell: (key, row) => {
            if (key !== "quantity") return;
            const field = input("quantity", "integer");
            quantityUnit(field, row.unit);
            field.required = true;
            field.value = row.quantity;
            field.setAttribute("aria-label", "Requested quantity for " + row.name);
            field.addEventListener("input", () => {
                if (field.checkValidity()) {
                    invalid.delete(row.id);
                    const item = cart.get(row.id);
                    cart.set(row.id, { ...item, count: field.valueAsNumber });
                } else {
                    invalid.add(row.id);
                }
                queueQuote();
            });
            fields.set(row.id, field);
            return field;
        },
        buttons: row => [cartQuantityAction(row, "Remove", () => cart.get(row.id)?.count ?? 0, amount => {
            const item = cart.get(row.id);
            const remaining = roundCartQuantity(item.count - amount);
            const field = fields.get(row.id);
            if (remaining > 0) {
                field.value = remaining;
                field.dispatchEvent(new Event("input"));
            } else {
                cart.delete(row.id);
                invalid.delete(row.id);
                field.closest("tr").remove();
                updateCartLabel();
                queueQuote();
            }
        })]
    }, ["id"]);
    box.append(summary);

    async function refreshQuote(requireAcceptance = false) {
        const current = ++revision;
        const selected = new Map([...cart.values()].map(item => [String(item.id), item]));
        summary.replaceChildren();
        if (!selected.size) return;
        if (invalid.size) {
            summary.append(node("p", "Enter a valid quantity for each product."));
            return;
        }

        const order = { items: [...selected.values()].map(row => row.id + "," + row.count).join("\n") };
        try {
            const { subtotal, discount, payable, products } = await request("sales/quote-cart", order);
            if (current !== revision || !summary.isConnected) return;
            for (const product of products) {
                const item = selected.get(String(product.product_id));
                table(card(summary, item.name + " · " + item.count + " " + item.unit), product.prices);
                order["quote_" + product.product_id] = product.quote;
            }
            order.expected_payable = payable;
            summary.append(node("p", "Grand total before discount: " + display("subtotal", subtotal)));
            if (Number(discount) > 0) summary.append(node("p", "Discount: " + display("amount", discount)));
            summary.append(node("p", "Final payable amount: " + display("total", payable)));
            const place = button("Place order", async () => {
                try {
                    const result = await submitCustomerOrder(order, false);
                    cart.clear();
                    updateCartLabel();
                    await load("sales");
                    await orderDetail("sales", result.id);
                } catch (error) {
                    if (error.status !== 409) throw error;
                    await refreshQuote(true);
                }
            }, "primary");
            const changed = products.some(product =>
                selected.get(String(product.product_id)).quote !== product.quote);
            if (changed || requireAcceptance) {
                summary.append(priceAcceptance("I confirm these quantities and prices.", place));
            }
            summary.append(place);
        } catch (error) {
            if (current === revision && summary.isConnected) summary.append(node("p", error.message));
        }
    }

    await refreshQuote();
}


function orderPaymentStatus(order) {
    const { payment, ...details } = order;
    const balance = order.balance ?? Number(order.total) - Number(order.paid);
    const status = order.status === "CANCELLED" || (order.status === "PENDING" && Number(order.paid) === 0 && !order.supplier)
        ? order.status :
        balance <= 0 ? "Paid" : Number(order.paid) > 0 ? "Partially paid" : "Unpaid";
    return { ...details, payment, payment_status: status };
}

function saleReturnForm(parent, orderId, allocations) {
    const eligible = allocations.filter(batch => Number(batch.returnable_quantity) > 0);
    if (!eligible.length) return;

    const batchChoices = eligible.map((batch, index) => [
        index, batch.product + " · Batch #" + batch.batch_id + " · " +
            (batch.supplier ?? "Supplier unavailable") + " · " + batch.returnable_quantity + " " + batch.unit
    ]);
    const submitReturn=transactionSubmit("returns/add");
    const element = form(parent, "Record customer return", {
        batch: batchChoices,
        quantity: "integer",
        reason: "text",
        decision: [
            ["", "Choose how to handle the return"],
            ["WARRANTY", "Defective · return to original supplier"],
            ["EXPIRED", "Warranty expired · record as loss"],
            ["RESTOCK", "Sellable · return to original stock"],
            ["OTHER", "Other · keep on hold"]
        ]
    }, async data => {
        const batch = eligible[Number(data.batch)];
        await submitReturn({
            order_id: orderId, product_id: batch.product_id, batch_id: batch.batch_id,
            quantity: data.quantity, reason: data.reason, decision: data.decision
        }, false);
        await orderDetail("sales", orderId);
        labelText(byId("dialogStatus"), "Customer return recorded.");
    });
    const updateQuantity = () => {
        const batch = eligible[Number(element.elements.batch.value)];
        const field = element.elements.quantity;
        quantityUnit(field, batch.unit);
        field.max = batch.returnable_quantity;
        localizeCaption(field.closest("label").firstChild, "Quantity (" + batch.unit + ")");
    };
    element.elements.reason.maxLength = 400;
    element.elements.batch.addEventListener("change", updateQuantity);
    updateQuantity();
    element.parentElement.classList.add("no-print");
}

function customerReturns(parent, entries) {
    table(parent, entries, {
        key: "order_id",
        open: row => orderDetail("sales", row.order_id),
        buttons: row => row.status !== "SUPPLIER_PENDING" ? [] : [button("Mark sent", async () => {
            if (confirm("Confirm this item has been sent to " + row.supplier + "?")) {
                await mutate("returns/send", { id: row.id });
            }
        })]
    });
}

async function supplierReturns(history, pageVersion) {
    const submitReturn=transactionSubmit("supplier-returns/add");
    table(card(content, "Supplier return history"), history);
    const batches = await request("supplier-returns/options");
    if (pageVersion !== version) return;
    const locations = options.shops.filter(shop => batches.some(batch => String(batch.shop_id) === String(shop.id)));
    if (!locations.length) {
        card(content).append(node("p", "No stock with a recorded supplier is available to return."));
        return;
    }
    form(content, "Return stock to supplier", {
        shop_id: choices(locations), batch_id: [["", "Select a batch"]],
        quantity: "integer", reason: "text"
    }, async (data) => {
        if (confirm("Record this shipment to the batch supplier and deduct it from stock?")) {
            await submitReturn(data);
        }
    }, {}, [], element => {
        const { shop_id: location, batch_id: batch, quantity, reason } = element.elements;
        localizeCaption(location.closest("label").firstChild, "Source Location");
        reason.maxLength = 400;
        const syncQuantity = () => {
            const selected = batches.find(row => String(row.id) === batch.value);
            quantity.disabled = !selected;
            quantityUnit(quantity, selected?.unit ?? "pcs");
            quantity.max = selected?.quantity ?? "";
            localizeCaption(quantity.closest("label").firstChild, selected ? "Quantity (" + selected.unit + ")" : "Quantity");
        };
        const syncBatches = () => {
            batch.replaceChildren(localizedOption("Select a batch", ""));
            for (const entry of batches.filter(row => String(row.shop_id) === location.value)) {
                batch.append(new Option(entry.product + " · #" + entry.id + " · " + entry.supplier
                    + " · " + entry.quantity + " " + entry.unit, entry.id));
            }
            quantity.value = "";
            syncQuantity();
        };
        location.addEventListener("change", syncBatches);
        batch.addEventListener("change", syncQuantity);
        syncBatches();
    });
}

async function orderDetail(tab, id) {
    const result = await request(tab + "/detail?id=" + id);
    const order = result.order;
    const sale = tab === "sales";
    const body = openDetail((sale ? "Sales receipt #" : "Purchase order #") + id, sale);
    result.order = orderPaymentStatus(order);
    const { order: receiptOrder, products, payments, ...otherSections } = result;
    sections(body, { order: receiptOrder, products });
    const paymentSection = card(body, "Payments");
    table(paymentSection, payments);
    if (sale && user.role === "ADMIN" && order.payment === "CREDIT"
        && order.status !== "CANCELLED" && Number(order.balance) > 0) {
        form(paymentSection, "Edit due date", { due_date: "date" }, async (data) => {
            await mutate("sales/edit-due-date", { id, ...data }, false);
            await load(tab);
            await orderDetail(tab, id);
            labelText(byId("dialogStatus"), "Due date updated.");
        }, order, [], (element) => {
            element.elements.due_date.min = todayInKabul();
        }).parentElement.classList.add("no-print");
    }
    const canRecordPayment = Number(order.balance) > 0 && (sale
        ? order.status !== "CANCELLED"
        : order.status === "RECEIVED" && order.payment === "CREDIT");
    if (canRecordPayment) {
        const submitPayment=transactionSubmit(tab + "/pay");
        form(paymentSection, sale ? "Record payment" : "Record supplier payment", { amount: "money" }, async (data) => {
            await submitPayment({ id, ...data }, false);
            await load(tab);
            await orderDetail(tab, id);
            labelText(byId("dialogStatus"), "Payment recorded.");
        }, {}, [], (element) => {
            element.elements.amount.min = "0.01";
            element.elements.amount.max = order.balance;
        }).parentElement.classList.add("no-print");
    }
    sections(body, otherSections);
    if (sale && order.status === "COMPLETED" && user.role !== "CUSTOMER") {
        saleReturnForm(body, id, result.batch_allocations ?? []);
    }
    reportActions(body, (sale ? "Sales receipt " : "Purchase order ") + id, result);
    if (sale && order.status === "PENDING" && user.role === "CUSTOMER") {
        const review = card(body, "Order Prices");
        review.append(button("Review current FIFO prices", async () => {
            const result = await request("sales/review-prices", { id });
            review.replaceChildren(node("h3", "Confirm current FIFO prices"));
            for (const product of result.products) {
                table(card(review, product.product), product.prices);
            }
            review.append(node("p", "Total after discount: " + display("total", result.total)));
            const accept = button("Confirm prices", async () => {
                const data = { id, accept: 1, expected_total: result.total };
                for (const product of result.products) data["quote_" + product.product_id] = product.quote;
                await mutate("sales/review-prices", data, false);
                await load("sales");
                await orderDetail("sales", id);
            }, "primary");
            review.append(priceAcceptance("I accept these prices.", accept), accept);
        }));
    }

    if (order.status === "PENDING" && user.role !== "CUSTOMER") {
        body.append(button(sale ? "Complete sale" : "Confirm received stock",
            () => mutate(tab + (sale ? "/complete" : "/receive"), { id }), "primary"));
        if (Number(order.paid) === 0) {
            body.append(button("Cancel order", () => mutate(tab + "/cancel", { id })));
        }
    }
}

function quantityUnit(field, unit = "pcs") {
    field.step = unit === "pcs" ? "1" : "0.001";
    field.min = field.step;
    field.setAttribute("aria-label", "Quantity (" + unit + ")");
}

function basePurchaseQuantity(quantity, unitsPerPackage, unit) {
    if (!unitsPerPackage) return quantity;
    const packages = Number(quantity);
    const factor = Number(unitsPerPackage);
    if (!Number.isInteger(packages) || packages < 1 || !Number.isFinite(factor) || factor <= 0)
        throw new Error("Enter a whole package count and a positive amount per package.");
    const thousandths = Math.round(factor * 1000);
    if (Math.abs(factor - thousandths / 1000) > 1e-9 || !Number.isSafeInteger(packages * thousandths))
        throw new Error("Use up to three decimals for the amount per package.");
    const total = packages * thousandths / 1000;
    if (unit === "pcs" && !Number.isInteger(total))
        throw new Error("Quantity in pcs must be a whole number.");
    return String(total);
}

function todayInKabul() {
    return new Intl.DateTimeFormat("sv-SE", { timeZone: "Asia/Kabul" }).format(new Date());
}

function transactionSubmit(path) {
    let previous;
    let id;
    return async (data, refresh = true) => {
        const key = new URLSearchParams(data).toString();
        if (key !== previous) {
            previous = key;
            id = crypto.randomUUID();
        }
        const result = await mutate(path, { ...data, request_id: id }, refresh);
        previous = undefined;
        return result;
    };
}

const submitCustomerOrder = transactionSubmit("sales/checkout");

function orderLines(container, stock, shop, lines, destination = null) {
    const area = node("div", undefined, "wide");
    area.append(node("h3", "Order products"));
    const availableProducts = () => stock.filter(item =>
        String(item.shop_id) === shop.value && Number(item.quantity) > 0);
    function addLine() {
        const row = node("div", undefined, "order-line");
        const product = input("product", []);
        product.required = true;
        const productLabel = node("label", "Product", "order-line-product");
        productLabel.append(product);
        const quantity = input("quantity", "integer");
        quantity.required = true;
        quantity.value = 1;
        const label = node("label");
        const caption = document.createTextNode("");
        label.append(caption, quantity);
        const availability = node("span", "", "order-line-availability");
        availability.setAttribute("aria-live", "polite");
        const alarm = input("stock_alarm", "integer");
        const alarmLabel = node("label", "Low Stock Alert at destination");
        alarm.placeholder = "Optional";
        alarmLabel.append(alarm);
        const selectedProduct = () => availableProducts().find(item => String(item.id) === product.value);
        function showStock() {
            const item = selectedProduct();
            const unit = item?.unit ?? "pcs";
            quantityUnit(quantity, unit);
            localizeCaption(caption, "Quantity (" + unit + ")");
            const capacity = item && destination ? transferCapacity(stock,destination.value,item.id) : null;
            quantity.max = item ? Math.min(Number(item.quantity),capacity ?? Infinity) : "";
            const available = item ? quantityDisplay(item.quantity, unit) : "";
            const summary = !item ? "" : capacity == null ? "{0} available" : "{0} available · Destination capacity: {1}";
            labelText(availability, summary, available, quantityDisplay(capacity, unit));
            if (destination) {
                quantityUnit(alarm,unit);
                alarm.min=0;
            }
        }
        function updateProducts() {
            const selected = product.value;
            product.replaceChildren(localizedOption("Select a product", ""),
                ...availableProducts().map(item => new Option(item.name, item.id)));
            product.value = [...product.options].some(option => option.value === selected) ? selected : "";
            showStock();
        }
        const line = { product, quantity, alarm, selectedProduct, updateProducts, showStock };
        product.addEventListener("change", showStock);
        lines.push(line);
        row.append(productLabel, label);
        if (destination) row.append(alarmLabel);
        row.append(button("Remove", () => {
            if (lines.length === 1) return;
            lines.splice(lines.indexOf(line), 1);
            row.remove();
        }));
        row.append(availability);
        area.insertBefore(row, add);
        updateProducts();
    }
    const add = button("Add line", addLine);
    area.append(add);
    addLine();
    shop.addEventListener("change", () => lines.forEach(line => line.updateProducts()));
    destination?.addEventListener("change", () => lines.forEach(line => line.showStock()));
    container.append(area);
}

function transferCapacity(stock,shopId,productId) {
    const target=stock.find(item => String(item.shop_id)===String(shopId) && String(item.id)===String(productId));
    return target?.max_quantity == null ? null : Math.max(0,roundCartQuantity(Number(target.max_quantity)-Number(target.quantity)));
}

function orderLinePayload(lines, destination = null, stock = []) {
    const requested=new Map();
    const data={};
    for (const { selectedProduct,quantity,alarm } of lines) {
        const item=selectedProduct();
        if (!item) throw new Error("Select an available product for each line.");
        const previous=requested.get(item.id) ?? 0;
        if (previous && destination===null) throw new Error("Add each product once and enter its combined quantity.");
        const count=roundCartQuantity(previous+Number(quantity.value));
        if (count>Number(item.quantity)) throw new Error(item.name + ": only " + item.quantity + " " + item.unit + " available.");
        const capacity=destination===null ? null : transferCapacity(stock,destination,item.id);
        if (capacity!==null && count>capacity)
            throw new Error(item.name + ": only " + capacity + " " + item.unit + " can be transferred to the destination.");
        const key="alarm_" + item.id;
        if (alarm.value!=="") {
            if (data[key]!=null && Number(data[key])!==Number(alarm.value))
                throw new Error(item.name + ": use one destination alarm for the combined quantity.");
            data[key]=alarm.value;
        }
        requested.set(item.id,count);
    }
    data.items=[...requested].map(([id,count]) => id + "," + count).join("\n");
    return data;
}


function setupOrderDueDate(element) {
    const { payment, due_date: dueDate } = element.elements;
    const updateDueDate = () => {
        const credit = payment.value === "CREDIT";
        dueDate.disabled = !credit;
        dueDate.required = credit;
        dueDate.min = todayInKabul();
    };
    payment.addEventListener("change", updateDueDate);
    updateDueDate();
}

async function orderTab(tab, rows, pageVersion, purchaseProductId, purchaseShopId) {
    const sale = tab === "sales";
    if (user.role !== "CUSTOMER") {
        const debts = rows.filter(row => Number(row.balance) > 0 && (sale
            ? row.status === "COMPLETED"
            : row.status === "RECEIVED" && row.payment === "CREDIT"))
            .map(({ id, customer, supplier, items_purchased, total, paid, balance, due_date, due_status }) => ({
                ...(sale ? { customer } : { supplier }),
                order_id: id, items_purchased, total, paid, balance, due_date, due_status
            }));
        const outstanding = debts.reduce((sum, row) => sum + Math.round(Number(row.balance) * 100), 0);
        const debtSection = card(content, sale ? "Customer debtors" : "Supplier debts");
        const amount = (outstanding / 100).toLocaleString("en", { maximumFractionDigits: 2 });
        const outstandingLine = node("p");
        labelText(outstandingLine, "Total outstanding: {0}", amount + " AFN");
        debtSection.append(outstandingLine);
        table(debtSection, debts, {
            key: "order_id", open: row => orderDetail(tab, row.order_id),
            cell: (key, row) => key === "due_status" && row.due_status === "Overdue"
                ? node("span", row.due_status, "stock-badge stock-warning") : null
        });
    }
    const box = card(content);
    table(box, sale ? rows : rows.map(orderPaymentStatus), { key: "id", open: (row) => orderDetail(tab, row.id) }, sale ? ["supplier", "received_at", "items_purchased", "due_status"] : ["customer", "discount", "items_purchased", "due_status"]);
    if (user.role === "CUSTOMER") return;
    const productRows = await request("products/list");
    const customers = sale ? await request("customers/list") : [];
    if (version !== pageVersion) return;
    const warehouse = options.shops.find(shop => Number(shop.warehouse) === 1);
    if (!sale && !options.shops.length) {
        card(content).append(node("p", "Add a location in Shops before creating a purchase order."));
        return;
    }
    const selected = sale ? null : productRows.find(product => String(product.id) === String(purchaseProductId));
    const paymentFields = { payment: [["CASH", "Cash"], ["CREDIT", "Credit"]], due_date: "date" };
    if (sale) {
        const lines = [];
        const stock = await request("products/batch-stock");
        if (version !== pageVersion) return;
        const products = new Map(productRows.map(product => [String(product.id), product]));
        const available = stock.flatMap(location => {
            const product = products.get(String(location.product_id));
            return product ? [{ ...product, shop_id: location.shop_id, quantity: location.sellable_quantity }] : [];
        });
        const submit = transactionSubmit("sales/add");
        form(content, "New sales order", {
            shop_id: choices(options.shops.filter(shop => Number(shop.warehouse) === 0)),
            customer_id: choices(customers), ...paymentFields
        }, async data => {
            const result = await submit({ ...data, ...orderLinePayload(lines) });
            await orderDetail("sales", result.id);
        }, {}, ["due_date"], element => {
            setupOrderDueDate(element);
            orderLines(element, available, element.elements.shop_id, lines);
        });
        return;
    }
    if (!warehouse) {
        card(content).append(node("p", "Set up a warehouse in Shops before purchasing new products."));
        return;
    }
    {
        const warehouseStock=await request("inventory/list?warehouse=1");
        if (version!==pageVersion) return;
        const stockByProduct=new Map(warehouseStock.map(row => [String(row.shop_id)+":"+row.product_id,row]));
        const suggestions = new Map(productRows.map(product =>
            [product.name + " (#" + product.id + ")", product]));
        const lines = [];
        const definitions = {
            name: "text", category_id: categoryPicker(), quantity: "integer",
            unit: [["", "Choose a unit"], ["pcs", "pcs"], ["kg", "kg"], ["L", "L"]],
            cost: "money", price: "money", units_per_package: "money", expiry_date: "date",
            alarm: "integer", warehouse_maximum_stock: "integer"
        };
        const optional = ["expiry_date", "units_per_package", "alarm", "warehouse_maximum_stock"];
        const list = node("datalist");
        list.id = "purchase-product-suggestions";
        for (const [label, product] of suggestions) {
            list.append(new Option(product.category + " · " + product.price + " AFN", label));
        }
        let previousSubmission;
        let requestId;
        const newProduct = form(content, "New purchase order", {
            supplier_id: choices(options.suppliers),
            shop_id: choices(options.shops.filter(shop => Number(shop.warehouse) === 1)),
            payment: paymentFields.payment, due_date: "date"
        }, async (header) => {
            const payload = { ...header, line_count: lines.length };
            const requested=new Map();
            lines.forEach(({ fields }, index) => {
                const data = Object.fromEntries(Object.entries(fields)
                    .filter(([, field]) => !field.disabled)
                    .map(([key, field]) => [key, field.value]));
                const existing = suggestions.get(data.name.trim());
                if (existing) data.product_id = existing.id;
                const changed=fields.warehouse_maximum_stock.dataset.changed==="1";
                if (!changed) delete data.warehouse_maximum_stock;
                const stock=existing && stockByProduct.get(header.shop_id+":"+existing.id);
                const unit=existing?.unit ?? data.unit;
                const key=existing?.id ?? data.name.trim().toLowerCase()+":"+data.category_id;
                const item=requested.get(key) ?? {
                    name:existing?.name ?? data.name, current:stock?.quantity ?? 0, incoming:0,
                    maximum:stock?.max_quantity, alarm:stock?.alarm, unit, changed:false
                };
                item.incoming=roundCartQuantity(item.incoming+Number(basePurchaseQuantity(data.quantity,data.units_per_package,unit)));
                if (changed) {
                    if (item.changed && item.maximum!==data.warehouse_maximum_stock)
                        throw new Error(item.name + ": use the same warehouse maximum for repeated products.");
                    item.maximum=data.warehouse_maximum_stock;
                    item.changed=true;
                }
                if (data.alarm) item.alarm=data.alarm;
                requested.set(key,item);
                payload["line_" + index] = new URLSearchParams(data).toString();
            });
            for (const item of requested.values()) {
                try {
                    validateWarehouseLimit(item.current,item.incoming,item.maximum,item.alarm,item.unit,item.changed);
                } catch (error) {
                    throw new Error(item.name + ": " + error.message);
                }
            }
            const submission = new URLSearchParams(payload).toString();
            if (submission !== previousSubmission) {
                previousSubmission = submission;
                requestId = crypto.randomUUID();
            }
            const result = await mutate("purchase/add-product-lines", { ...payload, request_id: requestId });
            await orderDetail("purchase", result.id);
        }, { supplier_id: selected?.supplier_id, shop_id: warehouse.id }, ["due_date"], element => {
            setupOrderDueDate(element);
            const requestedShop = options.shops.find(shop => String(shop.id) === String(purchaseShopId));
            if (requestedShop && Number(requestedShop.warehouse) !== 1) {
                element.prepend(node("p", "Receive this order at the warehouse, then transfer stock to " + requestedShop.name + ".", "wide"));
            }
            localizeCaption(element.elements.shop_id.closest("label").firstChild, "Destination Warehouse");
            element.append(list, node("h3", "Purchase Items", "wide"));
            const total = node("p", "", "wide");
            total.setAttribute("aria-live", "polite");
            const add = node("button", "Add line", "wide");
            add.type = "button";

            function addLine() {
                const row = node("div");
                row.style.display = "contents";
                const fields = {};
                for (const [key, definition] of Object.entries(definitions)) {
                    const label = node("label", fieldLabel(key));
                    const field = input(key, definition);
                    field.required = !optional.includes(key);
                    fields[key] = field;
                    label.append(field);
                    row.append(label);
                }

                localizeCaption(fields.alarm.closest("label").firstChild, "Low Stock Alert");
                const { name, category_id, price, alarm, cost, quantity, unit, units_per_package,
                    warehouse_maximum_stock:maximum } = fields;
                maximum.placeholder="Unlimited";
                maximum.addEventListener("input",() => { maximum.dataset.changed="1"; });
                const showMaximum=() => {
                    const existing=suggestions.get(name.value.trim());
                    const shop=element.elements.shop_id.value;
                    const stock=existing && stockByProduct.get(shop+":"+existing.id);
                    maximum.value=stock?.max_quantity ?? "";
                    maximum.dataset.changed="0";
                };
                element.elements.shop_id.addEventListener("change",showMaximum);
                fields.expiry_date.min = todayInKabul();
                name.setAttribute("list", list.id);
                name.autocomplete = "off";
                units_per_package.min = units_per_package.step = "0.001";
                const existingPrice = node("p", "", "wide");
                const lossWarning = node("p", "", "wide");
                lossWarning.setAttribute("aria-live", "polite");
                const showLossWarning = () => {
                    const loss = Number(cost.value) - Number(price.value);
                    const belowCost = cost.value !== "" && price.value !== "" && loss > 0;
                    lossWarning.hidden = !belowCost;
                    labelText(lossWarning, belowCost
                        ? "Loss Warning. Your selling price is lower than the purchase cost. Purchase Price: {0} · Sale Price: {1} · Loss per unit: {2}"
                        : "", cost.value + " AFN", price.value + " AFN", loss.toFixed(2) + " AFN");
                    const priceError = "Selling price must be at least the purchase cost.";
                    price.setCustomValidity(belowCost ? (window.imsI18n?.translate(priceError) ?? priceError) : "");
                };
                row.append(existingPrice, lossWarning);
                cost.addEventListener("input", showLossWarning);
                price.addEventListener("input", showLossWarning);
                const showProduct = () => {
                    const existing = suggestions.get(name.value.trim());
                    const baseUnit = existing ? (existing.unit ?? "pcs") : (unit.value || "pcs");
                    quantityUnit(quantity, baseUnit);
                    quantityUnit(maximum,baseUnit);
                    quantityUnit(alarm,baseUnit);
                    maximum.min=alarm.min=0;
                    if (units_per_package.value) quantity.min = quantity.step = "1";
                    localizeCaption(quantity.closest("label").firstChild, units_per_package.value ? "Packages" : "Quantity (" + baseUnit + ")");
                    localizeCaption(cost.closest("label").firstChild, "Purchase price (AFN/" + baseUnit + ")");
                    localizeCaption(price.closest("label").firstChild, "Sale price (AFN/" + baseUnit + ")");
                    localizeCaption(units_per_package.closest("label").firstChild, "{0} per package (optional)", { ui: baseUnit });
                    for (const field of [category_id, unit]) {
                        field.disabled = Boolean(existing);
                        field.closest("label").hidden = Boolean(existing);
                    }

                    labelText(existingPrice, existing ? "Suggested sale price: {0}" : "", existing?.price + " AFN/" + baseUnit);
                    existingPrice.hidden = !existing;
                    showLossWarning();
                };
                let previousProduct;
                name.addEventListener("input", () => {
                    const existing = suggestions.get(name.value.trim());
                    if (existing !== previousProduct) {
                        price.value = existing?.price ?? "";
                        previousProduct = existing;
                        showMaximum();
                    }
                    showProduct();
                });
                unit.addEventListener("change", showProduct);
                units_per_package.addEventListener("input", showProduct);
                showProduct();

                const heading = node("strong", "", "wide");
                const remove = node("button", "Remove", "wide");
                remove.type = "button";
                const line = { fields, heading, remove };
                remove.addEventListener("click", () => {
                    lines.splice(lines.indexOf(line), 1);
                    row.remove();
                    updateLines();
                    updateTotal();
                });
                row.prepend(heading);
                row.append(remove);
                add.before(row);
                lines.push(line);
                updateLines();
                updateTotal();
                return name;
            }

            function updateLines() {
                lines.forEach(({ heading, remove }, index) => {
                    labelText(heading, "Product " + (index + 1));
                    remove.hidden = lines.length === 1;
                });
                add.disabled = lines.length >= 50;
            }

            function updateTotal() {
                const groups=new Map();
                try {
                    for (const { fields } of lines) {
                        if (!fields.cost.value || !fields.quantity.value) continue;
                        const existing=suggestions.get(fields.name.value.trim());
                        const quantity=basePurchaseQuantity(fields.quantity.value,fields.units_per_package.value,
                            existing?.unit ?? fields.unit.value ?? "pcs");
                        const unitCost=Math.round(Number(fields.cost.value)*100);
                        const product=existing?.id ?? fields.name.value.trim().toLowerCase()+":"+fields.category_id.value;
                        const key=JSON.stringify([product,unitCost,fields.price.value,fields.expiry_date.value,
                            fields.alarm.value,fields.units_per_package.value]);
                        const current=groups.get(key) ?? { unitCost,quantity:0 };
                        current.quantity=roundCartQuantity(current.quantity+Number(quantity));
                        groups.set(key,current);
                    }
                } catch {
                    labelText(total, "Enter a valid quantity and package size to calculate the total.");
                    return;
                }
                const cents=[...groups.values()].reduce((sum,group)=>sum+Math.round(group.quantity*group.unitCost),0);
                const amount = value => (value / 100).toLocaleString("en", { minimumFractionDigits: 2 }) + " AFN";
                const summary = element.elements.payment.value === "CASH"
                    ? "Total: {0} · Paid: {1} · Balance: {2} · Cash balance recorded on receipt."
                    : "Total: {0} · Paid: {1} · Balance: {2}";
                labelText(total, summary, amount(cents), amount(0), amount(cents));
            }

            element.append(add, total);
            element.addEventListener("input", updateTotal);
            element.addEventListener("change", updateTotal);
            addLine();
            const first = lines[0].fields;
            if (selected) {
                first.name.value = selected.name + " (#" + selected.id + ")";
                first.cost.value = selected.cost;
                first.name.dispatchEvent(new Event("input"));
            }
            add.addEventListener("click", () => addLine().focus());
        });
        newProduct.id = "purchaseNewProduct";
    }
    if (selected) {
        const purchaseForm = byId("purchaseNewProduct");
        purchaseForm.scrollIntoView({ block: "nearest" });
        purchaseForm.querySelector('[name="quantity"]').focus();
    }
}

function periods(parent) {
    const row = node("div", undefined, "toolbar");
    for (const [period, label] of [["day", "Daily"], ["month", "Monthly"], ["year", "Yearly"]]) {
        row.append(button(label, () => {
            filters.period = period;
            return load(activeTab);
        }, filters.period === period ? "primary" : ""));
    }
    parent.append(row);
}

function warehouseActions(row) {
    return ["Add Stock", "Edit", ...(user.role === "ADMIN" && row.stock_status !== "Not stocked"
        ? ["Delete stock record"] : [])];
}

function warehouseColumns(row) {
    return {
        product_id:row.product_id, product:row.product, unit:row.unit, category:row.category,
        supplier:row.supplier, active_batch:row.active_batch, cost:row.cost, sale_price:row.price,
        current_stock:row.quantity, sellable_quantity:row.sellable_quantity,
        maximum_stock:row.max_quantity ?? "Unlimited", remaining_capacity:row.remaining_capacity ?? "Unlimited",
        earliest_expiry_date:row.earliest_expiry_date, location:row.location,
        low_stock_alarm:row.alarm, updated_at:row.updated_at, stock_status:row.stock_status
    };
}

function validateWarehouseLimit(current,incoming,maximum,alarm,unit,changed) {
    if (maximum==null || maximum==="") return;
    const limit=Number(maximum);
    if (changed && limit<=0) throw new Error("Maximum Stock must be positive. Leave it blank for Unlimited.");
    if (limit<Number(current))
        throw new Error("Maximum Stock cannot be less than Current Stock (" + current + " " + unit + ").");
    if (alarm!=null && alarm!=="" && Number(alarm)>limit)
        throw new Error("Low Stock Alarm cannot exceed Maximum Stock.");
    const capacity=Math.max(0,roundCartQuantity(limit-Number(current)));
    if (Number(incoming)>capacity)
        throw new Error("Only " + capacity + " " + unit + " can be added to this warehouse.");
}


async function staffTab(tab, rows, pageVersion) {
    if (tab === "shops" || tab === "suppliers") {
        const supplierFields = { name: "text", phone: "tel", email: "email", address: "text" };
        const optionalContacts = ["phone", "email", "address"];
        const editSupplier = (row) => form(openDetail(row.name), "Edit supplier", supplierFields,
            (data) => mutate("suppliers/edit", { ...data, id: row.id }), row, optionalContacts);
        table(card(content), rows, {
            buttons: user.role === "ADMIN" ? (row) => [
                ...(tab === "suppliers" ? [button("Edit", () => editSupplier(row))] : []),
                button("Delete", async () => {
                    const question = tab === "shops"
                        ? "Delete " + row.name + " (#" + row.id + ") from active locations?"
                        : "Delete supplier " + row.name + " (#" + row.id + ")?";
                    if (confirm(question)) await mutate(tab + "/delete", { id: row.id });
                })
            ] : undefined,
            key: "name", open: async (row) => {
                const result = await request(tab + "/detail?id=" + row.id);
                const body = openDetail(row.name);
                sections(body, result);
                reportActions(body, titles[tab] + " report " + row.name, result);
                if (tab === "shops" && user.role === "ADMIN") {
                    form(body, "Change location name", { name: "text" },
                        (data) => mutate("shops/rename", { ...data, id: row.id }), row);
                }
                if (tab === "shops" && !options.shops.some((shop) => shop.warehouse)) {
                    body.append(button("Set as warehouse", async () => {
                        if (confirm("Use " + row.name + " as the central warehouse?"))
                            await mutate("shops/warehouse", { id: row.id });
                    }));
                }
            }
        });
        if (user.role === "ADMIN") {
            const warehouseExists = tab === "shops" && options.shops.some(shop => Number(shop.warehouse) === 1);
            const locationTypes = warehouseExists ? [["0", "Retail shop"]] : [["0", "Retail shop"], ["1", "Warehouse"]];
            const fields = tab === "shops" ? { name: "text", address: "text", warehouse: locationTypes } :
                supplierFields;
            form(content, "Add " + (tab === "shops" ? "shop" : "supplier"), fields,
                (data) => mutate(tab + "/add", data), {}, optionalContacts);
        }
        return;
    }
    if (tab === "discounts") {
        table(card(content), rows, {
            key: "name", open: (row) => form(openDetail(row.name), "Customer discount", {
                discount: "money", discount_start: "date", discount_end: "date",
                discount_active: [["1", "Active"], ["0", "Inactive"]]
            }, (data) => mutate("discounts/edit", { ...data, id: row.id }), row, [], (element) => {
                const { discount_start: start, discount_end: end } = element.elements;
                const updateDateLimits = () => {
                    const today = todayInKabul();
                    start.min = today;
                    end.min = start.value > today ? start.value : today;
                };
                start.addEventListener("input", updateDateLimits);
                updateDateLimits();
            })
        });
        return;
    }
    if (tab === "profit") {
        profitDashboard(rows);
        return;
    }
    const productRows = ["inventory", "damage"].includes(tab) ? await request("products/list") : [];
    if (version !== pageVersion) return;
    if (tab === "operations") {
        periods(content);
        for (const [title, entries] of Object.entries(rows)) {
            const section = card(content, heading(title));
            if (title === "activity") activityTable(section, entries);
            else if (title === "sales") {
                const names = new Set(options.shops.map(shop => shop.name));
                table(section, entries, {
                    cell: (key, row) => key === "shop" && isShopFulfillment(row.shop, names)
                        ? node("span", row.shop) : null
                });
            } else table(section, entries);
        }
        return;
    } else if (tab === "inventory") {
        const categoriesByProduct = new Map(productRows.map(product => [String(product.id), product.category_id]));
        const parentByCategory = new Map(options.categories.map(category => [String(category.id), category.parent_id]));
        const panel = card(content);
        const bar = node("form", undefined, "product-filters");
        const search = input("q", "search");
        search.value = warehouseFilters.q;
        search.placeholder = "Search products";
        search.setAttribute("aria-label", "Search warehouse products");
        const submit = node("button", "Search");
        submit.type = "submit";
        const searchGroup = node("div", undefined, "product-search");
        searchGroup.append(search, submit);
        bar.append(searchGroup);

        const category = input("category", categoryPicker("All categories"), warehouseFilters.category);
        const statuses = [...new Set(rows.map(row => row.stock_status).filter(Boolean))].sort();
        const status = input("status", [["", "All statuses"], ...statuses.map(value => [value, value])]);
        status.value = warehouseFilters.status;
        for (const [labelText, field] of [["Category", category], ["Status", status]]) {
            const label = node("label", labelText);
            label.append(field);
            bar.append(label);
            field.addEventListener("change", () => {
                warehouseFilters[field.name] = field.value;
                bar.requestSubmit();
            });
        }

        const results = node("div");
        panel.append(bar, results);
        bar.addEventListener("submit", event => {
            event.preventDefault();
            warehouseFilters.q = search.value.trim();
            renderWarehouseRows();
        });

        function matchesCategory(row, selectedCategory) {
            if (!selectedCategory) return true;
            let id = categoriesByProduct.get(String(row.product_id));
            const visited = new Set();
            while (id != null && !visited.has(String(id))) {
                const key = String(id);
                if (key === selectedCategory) return true;
                visited.add(key);
                id = parentByCategory.get(key);
            }
            return false;
        }

        async function openWarehouseProduct(row) {
            const query = new URLSearchParams({ product_id: row.product_id, shop_id: row.shop_id });
            const batches = (await request("batches/list?" + query))
                .filter(batch => Number(batch.quantity) > 0);
            const body = openDetail(row.product + " · " + row.shop);
            const quantity = Number(row.quantity);
            const active = Number(batches[0]?.quantity ?? 0);
            const waiting = batches.slice(1).reduce((sum, batch) => sum + Number(batch.quantity), 0);
            const formatQuantity = value => quantityDisplay(value.toLocaleString("en", { maximumFractionDigits: 3 }), row.unit);
            inventoryMetrics(body, [
                ["Total Quantity", formatQuantity(quantity)],
                ["Active Quantity", formatQuantity(active)],
                ["Waiting Quantity", formatQuantity(waiting)]
            ]);
            const showExpiry = batches.some(batch => batch.expiry_date);
            table(card(body, "Warehouse Batches"), batches.map((batch, index) => ({
                batch_id: batch.batch_id, supplier: batch.supplier,
                purchase_price: batch.unit_cost, sale_price: batch.sale_price,
                qty: batch.quantity, status: index === 0 ? "Active" : "Waiting",
                ...(showExpiry ? { expiry_date: batch.expiry_date } : {})
            })));

            const admin=user.role==="ADMIN";
            if (!admin && row.stock_status==="Not stocked") return;
            const definitions=admin ? { location:"text",maximum_stock:"integer",low_stock_alarm:"integer" }
                : { location:"text" };
            const edit=form(body,"Stock Details",definitions,async data => {
                if (admin) validateWarehouseLimit(row.quantity,0,data.maximum_stock,data.low_stock_alarm,row.unit,true);
                await mutate(admin ? "inventory/location-limits" : "inventory/edit",{
                    ...data,shop_id:row.shop_id,product_id:row.product_id
                });
            },{ location:row.location,maximum_stock:row.max_quantity,low_stock_alarm:row.alarm },
            Object.keys(definitions),element => {
                if (!admin) return;
                for (const key of ["maximum_stock","low_stock_alarm"]) {
                    quantityUnit(element.elements[key],row.unit);
                    element.elements[key].min=key==="maximum_stock" ? element.elements[key].step : 0;
                }
                element.elements.maximum_stock.placeholder="Unlimited";
            });

            if (row.updated_at) edit.append(node("p", "Updated At: " + row.updated_at, "wide"));
        }

        function renderWarehouseRows() {
            const query = warehouseFilters.q.toLowerCase();
            const visible = rows.filter(row =>
                (!warehouseFilters.status || row.stock_status === warehouseFilters.status)
                && matchesCategory(row, warehouseFilters.category)
                && [row.product, row.product_id].some(value => String(value ?? "").toLowerCase().includes(query)));
            results.replaceChildren();
            table(results, visible.map(row => ({
                ...warehouseColumns(row), raw:row
            })), { tableClass:"warehouse-inventory-table", key:"product", open:row=>openWarehouseProduct(row.raw), buttons: ({ raw:row }) => {
                const actions = [button("Edit",
                    () => openWarehouseProduct(row))];
                if (user.role === "ADMIN" && row.stock_status !== "Not stocked") {
                    actions.push(button("Delete stock record", async () => {
                        if (Number(row.quantity) !== 0) throw new Error("Stock quantity must be zero before deleting the warehouse record.");
                        if (confirm("Delete the warehouse stock record for " + row.product + "?")) {
                            try {
                                await mutate("inventory/delete", { shop_id: row.shop_id, product_id: row.product_id });
                            } catch (error) {
                                if (error.status === 404 && error.message === "Unknown action.") {
                                    throw new Error("This Java server does not support warehouse deletion. Restart START.bat from the updated Inventory folder and open its printed address.");
                                }
                                throw error;
                            }
                        }
                    }, "stock-delete-button"));
                }
                const group = node("div", undefined, "warehouse-row-actions");
                actions.unshift(button("Add Stock", () => load("purchase", row.product_id), "add-stock-button"));
                group.append(...actions);
                return [group];
            } }, ["raw"]);
        }
        renderWarehouseRows();
    } else {
        table(card(content), rows);
    }
    const base = { shop_id: choices(options.shops), product_id: choices(productRows), quantity: "integer" };
    const warehouses = choices(options.shops.filter((shop) => Number(shop.warehouse) === 1));
    if (tab === "inventory" && warehouses.length === 0) {
        card(content).append(node("p", "Set up a warehouse in Shops before receiving or transferring stock."));
        return;
    }
    if (tab === "inventory") {
        card(content).append(button("Purchase a new product", async () => {
            await load("purchase");
            byId("purchaseNewProduct")?.querySelector('[name="name"]')?.focus();
        }, "primary"));
        if (user.role === "ADMIN") form(content, "Add category", {
            name: "text", parent_id: categoryPicker("Top-level category")
        }, (data) => mutate("products/category", data), {}, ["parent_id"]);
        if (user.role === "ADMIN" && options.categories.length) {
            const deleteCategory = form(content, "Delete category", {
                category_id: categoryPicker("Select a category", true)
            }, async data => {
                const category = options.categories.find(item => String(item.id) === data.category_id);
                if (!category || !confirm("Delete category " + category.name + "?")) return;
                await mutate("products/delete-category", data, false);
                if (String(filters.category) === data.category_id) filters.category = "";
                await load("inventory");
                labelText(byId("status"), "Category deleted.");
            });
            const deleteButton = deleteCategory.querySelector('button[type="submit"]');
            labelText(deleteButton, "Delete");
            deleteButton.dataset.actionIcon = "delete";
        }
    }
    if (tab === "damage") {
        const stocks = await request("inventory/list");
        if (version !== pageVersion) return;
        const element = form(content, "Record damaged products", { ...base, reason: "text" },
            transactionSubmit("damage/add"));
        const hint = node("p", "", "wide");
        element.prepend(hint);
        function stockHint() {
            const stock = stocks.find((row) =>
                row.product_id == element.elements.product_id.value && row.shop_id == element.elements.shop_id.value);
            const product = productRows.find((row) => row.id == element.elements.product_id.value);
            quantityUnit(element.elements.quantity, product?.unit);
            const message = product ? "Available: {0} · Cost: {1}" : "Available: {0}";
            labelText(hint, message, quantityDisplay(stock?.quantity ?? 0, product?.unit ?? "pcs"), product?.cost + " AFG");
        }
        element.addEventListener("change", stockHint);
        stockHint();
    }
}

function historyChart(history, dateFormat = { weekday: "short" }) {
    const chart = node("div", undefined, "line-chart");
    if (history.length) {
        const peak = Math.max(1, ...history.map(day => Number(day.revenue)));
        const scale = 10 ** Math.floor(Math.log10(peak));
        const ceiling = Math.ceil(peak / scale) * scale;
        const floor = Math.min(0, ...history.map(day => Number(day.revenue)));
        const yAt = value => 142 - (value - floor) / (ceiling - floor) * 124;
        const ticks = Array.from({ length: 5 }, (_, tick) =>
            (floor + (ceiling - floor) * tick / 4).toLocaleString("en", { maximumFractionDigits: 2 }));
        const plotStart = Math.max(52, 12 + Math.max(...ticks.map(label => label.length)) * 10);
        const plotEnd = 422;
        const points = history.map((day, index) => [
            plotStart + index * (plotEnd - plotStart) / Math.max(1, history.length - 1),
            yAt(Number(day.revenue))
        ]);
        const svgElement = (tag, attributes, label) => {
            const element = document.createElementNS("http://www.w3.org/2000/svg", tag);
            for (const [key, value] of Object.entries(attributes)) element.setAttribute(key, value);
            if (label !== undefined) element.textContent = label;
            return element;
        };
        const chartLabel = history.map(day => day.sale_day + ": " + day.revenue + " AFN").join(", ");
        const graph = svgElement("svg", { viewBox: "0 0 448 174", role: "img", "aria-label": chartLabel });
        ticks.forEach((label, tick) => {
            const y = 142 - tick * 31;
            graph.append(svgElement("line", { x1: plotStart, x2: plotEnd, y1: y, y2: y, class: "sales-grid-line" }));
            graph.append(svgElement("text", { x: plotStart - 8, y: y + 5, "text-anchor": "end" }, label));
        });
        const coordinates = points.map(point => point.join(",")).join(" ");
        graph.append(svgElement("polygon", { points: plotStart + "," + yAt(0) + " " + coordinates + " " + points.at(-1)[0] + "," + yAt(0), class: "sales-area" }));
        graph.append(svgElement("polyline", { points: coordinates, class: "sales-line" }));
        const weekdays = new Intl.DateTimeFormat("en", {
            ...dateFormat, timeZone: "UTC", calendar: "gregory"
        });
        points.forEach(([x, y], index) => {
            const dot = svgElement("circle", { cx: x, cy: y, r: 3.5, class: "sales-point" });
            dot.append(svgElement("title", {}, history[index].sale_day + " · " + history[index].revenue + " AFN"));
            const tick = svgElement("text", { x, y: 163, "text-anchor": "middle", class: "chart-date" });
            labelText(tick, weekdays.format(new Date(history[index].sale_day + "T00:00:00Z")));
            graph.append(dot, tick);
        });
        const plot = node("div", undefined, "line-chart-plot");
        plot.tabIndex = 0;
        plot.setAttribute("role", "region");
        plot.setAttribute("aria-label", "Chart plot");
        plot.append(graph);
        chart.append(plot);
    } else {
        chart.append(node("p", "No sales history found.", "empty"));
    }
    return chart;
}

function profitPeriodChange(value, previous) {
    const current = Number(value);
    const baseline = Number(previous);
    if (value == null || value === "" || !Number.isFinite(current) || !Number.isFinite(baseline)
        || baseline <= 0 || current < 0) return undefined;
    return ((current - baseline) / baseline) * 100;
}

function profitLabel(tone, label, definition) {
    const row = node("div", undefined, "profit-label");
    row.dataset.profitTone = tone;
    const icon = node("span", undefined, "profit-icon");
    icon.setAttribute("aria-hidden", "true");
    const text = node("div");
    text.append(node(definition ? "strong" : "span", label));
    if (definition) text.append(node("p", definition));
    row.append(icon, text);
    return row;
}

function profitDashboard(report) {
    const { summary, transactions, date, trend = [] } = report;
    const net = row => Number(row.net_profit) - Number(row.net_loss);
    const money = value => Number(value).toLocaleString("en", { maximumFractionDigits: 2 }) + " AFN";
    const {date: reportDate, sales_count, purchase_count, expense_count, damaged_count, ...exportAmounts} = summary;
    reportActions(byId("page-actions"), "Profit & Loss report", [exportAmounts], filters.period + " · " + reportDate);
    const periodName = { day: "Daily", month: "Monthly", year: "Yearly" }[filters.period];
    const previousPeriodLabel = { day: "day", month: "month", year: "year" }[filters.period];
    const periodLength = { day: 10, month: 7, year: 4 }[filters.period];
    const prior = date.slice(0, periodLength) < todayInKabul().slice(0, periodLength)
        && trend.at(-1)?.date === date ? trend.at(-2) : null;
    const metrics = [
        ["revenue", "Revenue", summary.revenue, prior?.revenue, "Income from completed sales."],
        ["cost", "Cost of Sold Items", summary.cost_of_sold_items, prior?.cost_of_sold_items, "Purchase cost of the items sold."],
        ["gross", "Gross Profit", summary.gross_profit, prior?.gross_profit, "Revenue minus cost of sold items."],
        ["operating", "Operating Expenses", summary.operating_expenses, prior?.operating_expenses, "Costs of running the business."],
        [net(summary) < 0 ? "loss" : "net", net(summary) < 0 ? "Net Loss" : "Net Profit",
            net(summary), prior ? net(prior) : null, "Gross profit minus operating expenses and damage. A negative result is a net loss."]
    ];
    inventoryMetrics(content, metrics.map(([, label, value, previous]) => [
        label, money(value), profitPeriodChange(value, previous),
        "Change from the previous " + previousPeriodLabel
    ]));
    Array.from(content.lastElementChild.children).forEach((tile, index) => {
        tile.dataset.profitTone = metrics[index][0];
    });
    content.lastElementChild.classList.add("profit-metrics");

    const controls = node("div", undefined, "profit-controls");
    periods(controls);
    const selectDate = input("profitDate", "date");
    selectDate.value = date;
    selectDate.setAttribute("aria-label", "Report date");
    selectDate.addEventListener("change", () => {
        filters.profitDate = selectDate.value;
        load("profit");
    });
    controls.append(selectDate);
    content.append(controls);

    const grid = node("div", undefined, "profit-layout");
    const [revenueMetric, cost, gross, operating, netMetric] = metrics;
    const totals = [
        revenueMetric, ["cost", "Cost of Sold Items (COGS)", cost[2]],
        gross, operating, ["damage", "Damage / Loss", summary.damage],
        ["expenses", "Expenses after Gross Profit", Number(summary.operating_expenses) + Number(summary.damage)],
        netMetric
    ];
    const summaryCard = card(grid, "Profit & Loss Summary (" + periodName + ")");
    summaryCard.classList.add("profit-summary");
    table(summaryCard, totals.map(([tone, description, amount]) => ({
        tone, description, amount_afn: money(amount)
    })), {
        cell: (key, row) => key === "description" ? profitLabel(row.tone, row.description) : null
    }, ["tone"]);

    const charts = node("div", undefined, "profit-charts");
    grid.append(charts);
    const chart = card(charts);
    const metric = input("profitTrend", [["gross_profit", "Gross Profit"], ["net", "Net Profit / Loss"], ["revenue", "Revenue"]]);
    metric.setAttribute("aria-label", "Profit trend metric");
    const plot = node("div");
    const render = () => {
        const labels = filters.period === "year" ? { year: "numeric" }
            : filters.period === "month" ? { month: "short" } : { weekday: "short" };
        plot.replaceChildren(historyChart(trend.map(point => ({
            sale_day: point.date, revenue: metric.value === "net" ? net(point) : point[metric.value]
        })), labels));
    };
    metric.addEventListener("change", render);
    const chartHeading = node("div", undefined, "profit-chart-heading");
    chartHeading.append(node("h2", "Profit Trend"), metric);
    chart.append(chartHeading, plot);
    render();

    const comparison = card(charts, "Revenue vs. Cost & Profit");
    const comparisonBody = node("div", undefined, "profit-comparison");
    const ring = node("div", undefined, "overview-ring");
    const center = node("div");
    center.append(node("strong", money(summary.revenue)), node("small", "Revenue"));
    ring.append(center);
    const revenue = Number(summary.revenue);
    if (revenue > 0) {
        const costs = Math.max(0, Math.min(100, 100 * Number(summary.cost_of_sold_items) / revenue));
        ring.style.background = "conic-gradient(var(--chart-2) " + costs + "%, var(--chart-0) " + costs + "%)";
    }
    const values = node("dl");
    for (const [tone, label, amount] of totals.filter((_, index) => [0, 1, 2, 3, 6].includes(index))) {
        const legend = node("dt");
        legend.append(profitLabel(tone, label));
        values.append(legend, node("dd", money(amount)));
    }
    comparisonBody.append(ring, values);
    comparison.append(comparisonBody);

    const terms = card(grid, "Key Terms (Explanation)");
    terms.classList.add("profit-terms");
    for (const [tone, label, , , definition] of metrics) {
        const term = node("div", undefined, "profit-term");
        term.dataset.profitTone = tone;
        term.append(profitLabel(tone, label, definition));
        terms.append(term);
    }
    content.append(grid);

    const activity = card(content, "Today's Transactions Summary");
    inventoryMetrics(activity, [
        ["Sales Orders", transactions.sales_count], ["Purchase Orders", transactions.purchase_count],
        ["Expenses", transactions.expense_count], ["Damaged Items", transactions.damaged_count]
    ]);
}

function unalertedStockLocations(locations, alerts) {
    const key = entry => entry.product_id + "/" + entry.shop_id;
    const alerted = new Set(alerts.map(key));
    return locations.filter(location => Number(location.quantity) > 0 && !alerted.has(key(location)));
}

function notSellableLocations(locations, alerts) {
    return unalertedStockLocations(locations, alerts)
        .filter(location => Number(location.sellable_quantity) === 0);
}

function shopInventoryStatus(stock) {
    const products = new Map();
    for (const location of stock) {
        if (Number(location.warehouse) !== 0) continue;
        const id = String(location.product_id);
        if (!products.has(id)) products.set(id, { stock: 0, sellable: 0, stock_status: [] });
        const product = products.get(id);
        product.stock += Number(location.quantity);
        product.sellable += Number(location.sellable_quantity);
        product.stock_status.push(stockLocationStatus(location));
    }
    const counts = { "In stock": 0, "Low stock": 0, "Out of stock": 0, "Not sellable": 0 };
    for (const product of products.values()) counts[productAvailability(product)]++;
    return { total: products.size, counts };
}

function paymentOrderLabel(kind) {
    switch (kind) {
        case "SALE": return "Sales order";
        case "PURCHASE": return "Purchase order";
        default: return "Order payment";
    }
}

function isShopFulfillment(label, storedShopNames) {
    return label === "Shop fulfillment" && !storedShopNames.has(label);
}

function dashboardTransactions(operations) {
    return [
        ...operations.sales.map(row => ({ type: "Sale", reference: row.id, details: row.shop, amount: row.total, time: row.created_at })),
        ...operations.received_purchases.map(row => ({ type: "Purchase", reference: row.id, details: row.product + " · " + row.supplier,
            amount: row.subtotal ?? Number(row.quantity) * Number(row.unit_price), time: row.received_at })),
        ...operations.payments.map(row => ({ type: "Payment", reference: row.order_id, details: paymentOrderLabel(row.kind), amount: row.amount, time: row.created_at })),
        ...operations.stock_movements.map(row => ({ type: heading(row.kind.toLowerCase()), reference: null, details: row.product,
            amount: Number(row.loss) || null, time: row.created_at }))
    ].sort((first, second) => String(second.time).localeCompare(String(first.time)));
}

async function overview(current) {
    const [profit, operations, notices, catalog, settings, stock] = await Promise.all([
        request("profit/list?period=day"),
        request("operations/list?period=day&overview=1"),
        request("notifications/list?overview=1"), request("products/list"),
        request("products/options"), request("products/batch-stock")
    ]);
    if (current !== version) return;
    byId("page-context").replaceChildren(node("p", "Welcome back, " + user.name));
    reportActions(byId("page-actions"), "Dashboard report", { profit_and_loss: profit, sales: operations.sales.map(orderPaymentStatus), low_stock: notices.low_stock }, "Today");
    const previousRevenue = Number(operations.sales_history?.at(-2)?.revenue);
    const latestRevenue = Number(profit[0].revenue);
    const revenueTrend = previousRevenue > 0 ? (latestRevenue - previousRevenue) / previousRevenue * 100
        : previousRevenue === 0 && latestRevenue === 0 ? 0 : undefined;
    inventoryMetrics(content, [
        ["Revenue Today", display("revenue", profit[0].revenue), revenueTrend],
        ["Sales Today", operations.sales.length],
        ["Net Profit Today", (profit[0].net_profit - profit[0].net_loss).toFixed(2) + " AFN"],
        ["Low-Stock Alerts (All Locations)", notices.low_stock.length]
    ]);
    const shortcuts = card(content, "Quick Actions");
    shortcuts.classList.add("overview-quick");
    const buttons = node("div", undefined, "actions overview-shortcuts");
    for (const tab of ["products", "sales", "purchase", "profit"]) buttons.append(button(titles[tab], () => load(tab)));
    shortcuts.append(buttons);

    const panels = node("div", undefined, "overview-panels");
    content.append(panels);
    const salesPanel = card(panels, "Sales Overview (Last 7 Days)");
    const history = operations.sales_history ?? [];
    salesPanel.append(historyChart(history));

    const inventory = card(panels, "Inventory Status (Shops)");
    const { total: trackedProducts, counts: stockCounts } = shopInventoryStatus(stock);
    const statuses = Object.keys(stockCounts);
    inventory.append(node("p", "Each product tracked at a retail shop is counted once across all shops.", "overview-scope"));
    const statusPanel = node("div", undefined, "overview-status");
    const ring = node("div", undefined, "overview-ring");
    let boundary = 0;
    const stops = statuses.map((status, index) => {
        const start = boundary;
        boundary += trackedProducts ? stockCounts[status] / trackedProducts * 100 : 0;
        return "var(--chart-" + index + ") " + start + "% " + boundary + "%";
    });
    if (trackedProducts) ring.style.background = "conic-gradient(" + stops.join(", ") + ")";
    const ringLabel = node("div");
    ringLabel.append(node("strong", String(trackedProducts)), node("small", "Products"));
    ring.append(ringLabel);
    const legend = node("ul", undefined, "overview-legend");
    statuses.forEach((status, index) => {
        const entry = node("li", status + " · " + stockCounts[status]);
        entry.style.setProperty("--legend-color", "var(--chart-" + index + ")");
        legend.append(entry);
    });
    statusPanel.append(ring, legend);
    inventory.append(statusPanel);

    const lowStock = card(panels, "Stock Alerts (All Locations)");
    lowStock.classList.add("overview-alerts");
    lowStock.append(node("p", "Alerts are counted per location, including warehouses and zero stock.", "overview-scope"));
    table(lowStock, notices.low_stock.slice(0, 4), {}, ["product_id", "shop_id"]);
    lowStock.append(button("View all stock alerts →", () => load("notifications"), "link", true));

    const transactions = dashboardTransactions(operations);
    const bottom = node("div", undefined, "overview-bottom");
    content.append(bottom);
    const storedShopNames = new Set(settings.shops.map(shop => shop.name));
    const transactionPanel = card(bottom, "Today's Transactions");
    transactionPanel.classList.add("overview-transactions");
    table(transactionPanel, transactions.slice(0, 8), {
        cell: (key, row) => {
            if (key === "reference" && row.type === "Sale")
                return button(String(row.reference), () => orderDetail("sales", row.reference), "link");
            if (key === "details" && row.type === "Sale" && isShopFulfillment(row.details, storedShopNames)) return node("span", row.details);
            return null;
        }
    });
    if (!transactions.length) {
        const columns = ["Type", "Reference", "Details", "Amount", "Time"];
        const wrap = node("div", undefined, "table-wrap");
        const grid = node("table");
        const header = grid.createTHead().insertRow();
        columns.forEach(label => header.append(node("th", label)));
        wrap.append(grid);
        const empty = transactionPanel.querySelector(".empty");
        if (empty) {
            labelText(empty, "No records found for today.");
            empty.before(wrap);
        }
    }
    inventoryMetrics(bottom, [
        ["Total Products", catalog.length],
        ["Total Shops", settings.shops.filter(shop => Number(shop.warehouse) === 0).length],
        ["Total Suppliers", settings.suppliers.length]
    ]);
}

async function load(tab, purchaseProductId = null, purchaseShopId = null) {
    const current = ++version;
    activeTab = tab;
    document.body.classList.remove("showing-product");
    document.body.dataset.view = tab;
    byId("page-actions").replaceChildren();
    byId("page-context").replaceChildren();
    content.replaceChildren();
    labelText(byId("status"), "Loading…");
    const title = tab === "cart" ? "Cart" :
        tab === "customers" && user.role === "CUSTOMER" ? "My account" : titles[tab];
    labelText(byId("title"), title);

    for (const item of byId("tabs").querySelectorAll("[data-tab]")) {
        const selected = item.dataset.tab === tab;
        item.toggleAttribute("aria-current", selected);
        const group = item.closest("details");
        if (selected && group) group.open = true;
    }
    if (tab !== "overview" && user.role !== "CUSTOMER") {
        const tabButton = byId("tabs").querySelector("[aria-current]");
        const group = tabButton?.closest("details")?.dataset.groupLabel;
        if (group) {
            const path = node("div", undefined, "page-breadcrumb");
            path.setAttribute("role", "navigation");
            path.setAttribute("aria-label", "Breadcrumb");
            if (user.role === "ADMIN") path.append(button("Dashboard", () => load("overview"), "link", true));
            const currentPage = node("span", title);
            currentPage.setAttribute("aria-current", "page");
            path.append(node("span", group), currentPage);
            byId("page-context").append(path);
        }
    }
    try {
        if (tab === "overview") {
            await overview(current);
        } else if (tab === "cart") {
            await renderCart();
        } else {
            const query = new URLSearchParams({ q: filters.q, period: filters.period });
            if (tab === "profit") {
                query.set("dashboard", "1");
                if (filters.profitDate) query.set("date", filters.profitDate);
            }
            if (tab === "inventory") query.set("warehouse", "1");
            if (tab === "products" && filters.category) query.set("category_id", filters.category);
            if (tab === "products" && user.role === "CUSTOMER" && filters.shop) query.set("shop_id", filters.shop);
            const [records, settings, stocks, notices] = await Promise.all([
                request(tab + "/list?" + query),
                user.role !== "CUSTOMER" || tab === "products" ? request("products/options") : null,
                tab === "products" && user.role !== "CUSTOMER" ? request("products/batch-stock") : null,
                tab === "products" && user.role !== "CUSTOMER" && filters.stockStatus === "Not sellable"
                    ? request("notifications/list?overview=1") : null
            ]);
            if (current !== version) return;
            const rows = ["sales", "purchase"].includes(tab) ? records.map(orderPaymentStatus) : records;
            options = settings;
            if (["inventory", "shops", "operations"].includes(tab)
                && options?.shops.some((shop) => !Object.hasOwn(shop, "warehouse"))) {
                throw new Error("This server is running an older backend. Close the old START.bat window, start the updated project, and open the address printed in that window.");
            }
            if (tab === "products") {
                if (notices) {
                    const byId = new Map(rows.map(row => [String(row.id), row]));
                    const locations = notSellableLocations(stocks, notices.low_stock)
                        .filter(location => !filters.shop || String(location.shop_id) === String(filters.shop));
                    products(locations.flatMap(location => {
                        const product = byId.get(String(location.product_id));
                        return product ? productStockRows([product], stocks, location.shop_id, true) : [];
                    }), productStockRows(rows, stocks, filters.shop));
                } else {
                    products(stocks ? productStockRows(rows, stocks, filters.shop) : rows);
                }
            }
            else if (["customers", "employees", "admins"].includes(tab)) await accounts(tab, rows);
            else if (tab === "notifications") sections(content, rows);
            else if (tab === "batches") batchTable(card(content),rows);
            else if (tab === "returns") customerReturns(card(content), rows);
            else if (tab === "supplier-returns") await supplierReturns(rows, current);
            else if (tab === "transfers") {
                table(card(content), rows, {
                    key: "id",
                    open: async row => sections(openDetail("Stock transfer #" + row.id),
                        await request("transfers/detail?id=" + row.id)),
                    buttons: row => row.status !== "PENDING" ? [] : [
                        button("Complete transfer", () => mutate("transfers/complete", { id: row.id })),
                        button("Cancel", () => mutate("transfers/cancel", { id: row.id }))
                    ]
                });
                const stock = (await request("inventory/list")).map(item => ({ ...item,id:item.product_id,name:item.product }));
                if (current !== version) return;
                const lines = [];
                const submit = transactionSubmit("transfers/add");
                form(content, "New transfer", {
                    shop_id: choices(options.shops), target_shop: choices(options.shops),
                    reason: "text", notes: "text"
                }, data => submit({ ...data, ...orderLinePayload(lines,data.target_shop,stock) }),
                {}, ["reason", "notes"], element => {
                    const { shop_id: source, target_shop: destination } = element.elements;
                    localizeCaption(source.closest("label").firstChild, "Source Shop");
                    localizeCaption(destination.closest("label").firstChild, "Destination Shop");
                    const updateDestinations = () => {
                        for (const option of destination.options) option.disabled = option.value === source.value;
                        if (source.value === destination.value)
                            destination.value = [...destination.options].find(option => !option.disabled)?.value ?? "";
                        destination.setCustomValidity(destination.value && source.value !== destination.value
                            ? "" : "Choose two different locations.");
                    };
                    source.addEventListener("change", updateDestinations);
                    destination.addEventListener("change", updateDestinations);
                    updateDestinations();
                    orderLines(element,stock,source,lines,destination);
                });
            }
            else if (tab === "payroll") {
                table(card(content, "Salary payments"), rows);
                const staff = await request("payroll/options");
                if (current !== version) return;
                if (!staff.length || !options.shops.length) {
                    card(content).append(node("p", "Set a monthly salary in Employee List or Administrators and make sure an active location exists."));
                } else {
                    const today = todayInKabul();
                    form(content, "Record salary payment", {
                        account_id: [["", "Select staff member"], ...staff.map(person =>
                            [person.id, person.name + " (" + heading(person.role.toLowerCase()) + " · " + person.username + ") — "
                                + Number(person.monthly_salary).toLocaleString("en") + " AFN"])],
                        shop_id: choices(options.shops), salary_month: "month", paid_on: "date"
                    }, data => mutate("payroll/add", data), { salary_month: today.slice(0, 7), paid_on: today }, [], element => {
                        element.elements.paid_on.max = today;
                    });
                }
            }
            else if (tab === "expenses") {
                table(card(content), rows);
                form(content, "Record expense", {
                    shop_id: choices(options.shops), description: "text", amount: "money", expense_date: "date"
                }, transactionSubmit("expenses/add"));
            }
            else if (["sales", "purchase"].includes(tab)) await orderTab(tab, rows, current, purchaseProductId, purchaseShopId);
            else await staffTab(tab, rows, current);
            if (current === version && ["operations", "inventory", "damage", "sales", "purchase", "shops", "suppliers", "notifications"].includes(tab)) {
                const period = ["profit", "operations"].includes(tab)
                    ? { day: "Today", month: "This month", year: "This year" }[filters.period] : "";
                const reportRows = tab === "inventory"
                    ? rows.map(row => ({
                        ...warehouseColumns(row), actions:warehouseActions(row).join(" / ")
                    }))
                    : rows;
                reportActions(byId("page-actions"), titles[tab] + " report", reportRows, period);
            }
        }
        if (current === version) byId("status").textContent = "";
    } catch (error) {
        if (current === version) showError(error);
    }
}

async function initialize() {
    user = await request("auth/list");
    const identity = node("div", undefined, "identity-text");
    const name = node("strong");
    name.textContent = user.name;
    identity.append(name, node("small", heading(user.role.toLowerCase())));
    byId("identity").replaceChildren(identity);
    const tabs = user.role === "CUSTOMER" ? ["products", "cart", "sales", "customers"] :
        ["products", "inventory", "batches", "sales", "returns", "supplier-returns", "purchase", "transfers", "suppliers", "customers", "damage", "operations"];
    if (user.role === "ADMIN") {
        tabs.unshift("overview");
        tabs.push(...administration);
    }
    const navigation = byId("tabs");
    const addTab = (parent, tab) => {
        const label = user.role === "CUSTOMER" ?
            { cart: "Cart (0)", sales: "My orders", customers: "My account" }[tab] : null;
        const item = button(label || titles[tab], () => {
            filters.q = "";
            return load(tab);
        });
        item.dataset.tab = tab;

        parent.append(item);
    };
    if (user.role === "CUSTOMER") {
        for (const tab of tabs) addTab(navigation, tab);
    } else {
        if (tabs.includes("overview")) addTab(navigation, "overview");
        const groups = [
            ["Inventory", ["products", "inventory", "batches", "transfers", "damage"]],
            ["Sales & Purchases", ["sales", "purchase", "returns", "supplier-returns", "operations"]],
            ["Management", ["shops", "suppliers", "customers", "employees", "admins"]],
            ["Finance", ["discounts", "profit", "expenses", "payroll"]]
        ];
        for (const [label, entries] of groups) {
            const visibleTabs = entries.filter(tab => tabs.includes(tab));
            if (!visibleTabs.length) continue;
            const group = node("details", undefined, "sidebar-group");
            group.dataset.groupLabel = label;
            const links = node("div", undefined, "sidebar-group-links");
            if (label === "Inventory") group.open = true;
            group.append(node("summary", label), links);
            for (const tab of visibleTabs) addTab(links, tab);
            navigation.append(group);
        }
    }
    await load(tabs[0]);
    async function updateNotifications() {
        const notices = await request("notifications/list");
        const count = Object.values(notices).reduce((sum, list) => sum + list.length, 0);
        const notification = byId("notifications");
        labelText(notification, count ? "Notifications (" + count + ")" : "Notifications");
    }
    await updateNotifications();
    setInterval(() => updateNotifications().catch(() => {}), 30000);

    let displayedRevision = (await request("revision/list").catch(() => ({}))).revision;
    let editedVersion = -1;
    let syncing = false;
    content.addEventListener("input", () => { editedVersion = version; });
    setInterval(async () => {
        if (syncing || detail.open || editedVersion === version) return;
        syncing = true;
        const tabVersion = version;
        try {
            const { revision } = await request("revision/list");
            if (tabVersion !== version || detail.open || editedVersion === version) return;
            if (displayedRevision != null && revision !== displayedRevision) {
                if (activeTab !== "cart") await load(activeTab);
                await updateNotifications();
            }
            displayedRevision = revision;
        } catch {
            // Retry on the next interval if the server is temporarily unavailable.
        } finally {
            syncing = false;
        }
    }, 2000);
}

byId("notifications").onclick = () => load("notifications");
byId("close").onclick = () => detail.close();
byId("print").onclick = () => window.print();
byId("logout").onclick = async () => {
    try {
        await request("auth/logout", {});
        location.href = "/";
    } catch (error) {
        showError(error);
    }
};
initialize().catch(showError);























































