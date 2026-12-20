const assert = require("node:assert/strict");
const { readFileSync } = require("node:fs");
const path = require("node:path");
const { test } = require("node:test");
const vm = require("node:vm");

const source = readFileSync(path.join(__dirname, "../frontend/js/dashboard.js"), "utf8");
const bootstrap = /initialize\(\)\.catch\(showError\);\s*$/;
assert.match(source, bootstrap);
const { dashboardTransactions, shopInventoryStatus, isShopFulfillment } = vm.runInNewContext(
    source.replace(bootstrap, "({ dashboardTransactions, shopInventoryStatus, isShopFulfillment });"),
    {
        document: { getElementById: () => ({}), addEventListener() {} },
        window: { addEventListener() {} }
    }
);

function stock(productId, shopId, quantity, { warehouse = 0, sellable = quantity, alarm = null } = {}) {
    return {
        product_id: productId, shop_id: shopId, warehouse, quantity,
        sellable_quantity: sellable, alarm
    };
}

function checkStatus(locations, expectedTotal, expectedCounts) {
    const result = shopInventoryStatus(locations);
    assert.equal(result.total, expectedTotal);
    assert.deepEqual({ ...result.counts }, expectedCounts);
    assert.equal(Object.values(result.counts).reduce((sum, count) => sum + count, 0), result.total);
}

test("a depleted retail product counts as out of stock even with a warehouse remainder", () => {
    checkStatus([
        stock(1, 11, 30), stock(2, 11, 12), stock(3, 12, 4), stock(4, 12, 8),
        stock(5, 11, 2, { alarm: 2 }),
        stock(6, 11, 0, { alarm: 1 }), stock(6, 90, 1, { warehouse: 1 }),
        stock(7, 90, 3, { warehouse: 1 })
    ], 6, { "In stock": 4, "Low stock": 1, "Out of stock": 1, "Not sellable": 0 });
});

test("retail locations contribute to one product count with consistent status precedence", () => {
    checkStatus([
        stock(1, 11, 0), stock("1", 12, 9, { alarm: 2 }),
        stock(2, 11, 2, { alarm: 2 }), stock(2, 12, 7),
        stock(3, 11, 5, { sellable: 0, alarm: 6 }), stock(3, 12, 0),
        stock(4, 11, 0), stock(4, 12, 0)
    ], 4, { "In stock": 1, "Low stock": 1, "Out of stock": 1, "Not sellable": 1 });
});

test("warehouse-only stock does not populate the retail chart", () => {
    checkStatus([stock(1, 90, 0, { warehouse: 1 }), stock(2, 90, 5, { warehouse: 1 })],
        0, { "In stock": 0, "Low stock": 0, "Out of stock": 0, "Not sellable": 0 });
});

test("sale and purchase payments use the linked order type, even without a matching same-day order row", () => {
    const rows = dashboardTransactions({
        sales: [{ id: 12, shop: "Retail fixture", total: 9, created_at: "2026-02-01 09:30:00" }],
        received_purchases: [{ id: 11, product: "Fixture item", supplier: "Fixture supplier", subtotal: 2,
            received_at: "2026-02-01 09:00:00" }],
        payments: [
            { order_id: 11, kind: "PURCHASE", amount: 2, created_at: "2026-02-01 10:00:00" },
            { order_id: 12, kind: "SALE", amount: 9, created_at: "2026-02-01 10:30:00" },
            { order_id: 10, kind: "PURCHASE", amount: 1, created_at: "2026-02-01 11:00:00" },
            { order_id: 9, amount: 3, created_at: "2026-02-01 11:30:00" }
        ],
        stock_movements: []
    });
    assert.deepEqual(Array.from(rows, row => [row.type, row.reference, row.details, row.amount]), [
        ["Payment", 9, "Order payment", 3],
        ["Payment", 10, "Purchase order", 1],
        ["Payment", 12, "Sales order", 9],
        ["Payment", 11, "Purchase order", 2],
        ["Sale", 12, "Retail fixture", 9],
        ["Purchase", 11, "Fixture item · Fixture supplier", 2]
    ]);
});

test("shop fulfillment display token does not translate a registered shop of the same name", () => {
    assert.equal(isShopFulfillment("Shop fulfillment", new Set(["Retail fixture"])), true);
    assert.equal(isShopFulfillment("Shop fulfillment", new Set(["Shop fulfillment"])), false);
    assert.equal(isShopFulfillment("Retail fixture", new Set()), false);
});