const inventoryThemeKey = "inventory-theme";
let inventoryTheme;
try {
    inventoryTheme = localStorage.getItem(inventoryThemeKey);
} catch {
    // Use the application default when storage is unavailable.
}
if (inventoryTheme !== "light" && inventoryTheme !== "dark") {
    inventoryTheme = "dark";
}
document.documentElement.dataset.theme = inventoryTheme;

document.addEventListener("DOMContentLoaded", () => {
    let toggle = document.getElementById("theme-toggle");
    if (!toggle) {
        toggle = document.createElement("button");
        toggle.id = "theme-toggle";
        toggle.type = "button";
        toggle.className = "public-theme-toggle";
        toggle.textContent = "Dark mode";
        document.body.append(toggle);
    }
    toggle.setAttribute("role", "switch");
    toggle.setAttribute("aria-label", "Dark mode");
    toggle.removeAttribute("aria-pressed");
    const track = document.createElement("span");
    track.className = "theme-track";
    track.setAttribute("aria-hidden", "true");
    const icons = {
        sun: "M12 2v2m0 16v2M2 12h2m16 0h2M5 5l1.5 1.5m11 11L19 19m0-14-1.5 1.5m-11 11L5 19M16 12a4 4 0 1 1-8 0 4 4 0 0 1 8 0Z",
        moon: "M20.8 15.1A9 9 0 0 1 8.9 3.2 9 9 0 1 0 20.8 15.1Z"
    };
    const svgNamespace = "http://www.w3.org/2000/svg";
    for (const [name, outline] of Object.entries(icons)) {
        const icon = document.createElementNS(svgNamespace, "svg");
        const path = document.createElementNS(svgNamespace, "path");
        icon.setAttribute("class", "theme-" + name);
        icon.setAttribute("viewBox", "0 0 24 24");
        icon.setAttribute("focusable", "false");
        path.setAttribute("d", outline);
        icon.append(path);
        track.append(icon);
    }
    const thumb = document.createElement("span");
    thumb.className = "theme-thumb";
    track.append(thumb);
    toggle.replaceChildren(track);
    const applyTheme = () => {
        document.documentElement.dataset.theme = inventoryTheme;
        toggle.setAttribute("aria-checked", String(inventoryTheme === "dark"));
        toggle.title = inventoryTheme === "dark" ? "Switch to light mode" : "Switch to dark mode";
    };
    applyTheme();
    toggle.addEventListener("click", () => {
        inventoryTheme = inventoryTheme === "dark" ? "light" : "dark";
        applyTheme();
        try {
            localStorage.setItem(inventoryThemeKey, inventoryTheme);
        } catch {
            // Keep the selected theme for this page.
        }
    });
});