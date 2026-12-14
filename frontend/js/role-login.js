const form = document.querySelector("form");
const role = form.id === "adminLoginForm" ? "ADMIN" : "EMPLOYEE";
const message = document.createElement("p");
message.className = "message";
message.setAttribute("role", "status");
form.append(message);
form.addEventListener("submit", async (event) => {
    event.preventDefault();
    try {
        await request("auth/login", {
            role,
            username: document.getElementById("username").value,
            password: document.getElementById("password").value
        });
        location.href = "/dashboard.html";
    } catch (error) {
        message.textContent = error.message;
    }
});

