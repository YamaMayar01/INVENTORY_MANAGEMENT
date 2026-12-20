const container = document.getElementById("authContainer");

function switchPanel(signup) {
    container.classList.toggle("active", signup);
    document.getElementById("signupMessage").textContent = "";
    document.getElementById("loginMessage").textContent = "";
}

for (const id of ["showSignup", "showLogin"]) {
    document.getElementById(id).addEventListener("click", (event) => {
        event.preventDefault();
        switchPanel(id.toLowerCase().includes("signup"));
    });
}

function value(id) { return document.getElementById(id).value; }

document.getElementById("signupForm").addEventListener("submit", async (event) => {
    event.preventDefault();
    try {
        await request("auth/signup", {
            name: value("customerName"),
            username: value("customerUsername"),
            phone: value("customerPhone"),
            email: value("customerEmail"),
            address: value("customerAddress"),
            password: value("customerPassword"),
            confirmPassword: value("confirmPassword")
        });
        switchPanel(false);
        event.target.reset();
        window.imsI18n.label(document.getElementById("loginMessage"), "Account created. Sign in.");
    } catch (error) {
        document.getElementById("signupMessage").textContent = error.message;
    }
});

document.getElementById("loginForm").addEventListener("submit", async (event) => {
    event.preventDefault();
    try {
        await request("auth/login", {
            role: "CUSTOMER",
            username: value("loginUsername"),
            password: value("loginPassword")
        });
        location.href = "/dashboard.html";
    } catch (error) {
        document.getElementById("loginMessage").textContent = error.message;
    }
});
