const { test, expect } = require("@playwright/test");
const crypto = require("node:crypto");
const path = require("node:path");
test("Activación sin QR y editor contra PostgreSQL", async ({ page }) => {
  const base = process.env.ADMIN_TEST_BASE;
  if (!base || !process.env.ADMIN_TEST_INVITE)
    throw Error("Iniciar desde Maven con -Dadmin.e2e=true");
  await page.route(base + "/**", (route) => {
    const name = new URL(route.request().url()).pathname;
    if (name.startsWith("/api/")) return route.continue();
    return route.fulfill({
      headers: {
        "Content-Security-Policy": "default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' https: data:; object-src 'none'; frame-ancestors 'none'; base-uri 'self'",
      },
      path: path.join(
        __dirname,
        "../dist/admin/browser",
        name === "/main.js"
          ? "main.js"
          : name === "/styles.css"
            ? "styles.css"
            : "index.html",
      ),
    });
  });
  await page.goto(base + "/activate");
  await expect(page.getByText("Solicitar otro enlace")).toBeVisible();
  await expect(page.getByLabel("Contraseña")).toHaveCount(0);
  await page.goto(base + "/login");
  await expect(page.locator(".auth-card")).toHaveCSS("max-width", "440px");
  await page.goto(base + "/activate#" + process.env.ADMIN_TEST_INVITE);
  await expect(page.getByLabel("Contraseña")).toBeVisible();
  await page.reload();
  await page
    .getByLabel("Contraseña")
    .fill("Aa1!"+crypto.randomBytes(20).toString("hex"));
  await page.getByText("Continuar").click();
  await expect(page.getByText("Modo simulado", { exact: false })).toBeVisible();
  await expect(
    page.getByRole("button", { name: "Usuarios internos" }),
  ).toHaveCount(0);
  await expect(page.locator(".sidebar")).toHaveCSS("width","240px");
  await page.getByTitle("Alternar menú").click();
  await expect(page.locator(".sidebar")).toHaveCSS("width","56px");
  await page.getByTitle("Alternar menú").click();
  await page.getByRole("button",{name:"Eventos",exact:true}).click();
  await expect(page.locator("tbody tr").first()).toBeVisible();
  await page.getByRole("button", { name: "Landing", exact: true }).click();
  await page.getByRole("button", { name: "+ HERO" }).first().click();
  await page.getByText("Guardar borrador").click();
  await expect(page.getByText("Cambios guardados.")).toBeVisible();
  await page.setViewportSize({ width: 390, height: 844 });
  await page.getByText("Vista previa").click();
  await expect(page.getByText("Móvil", { exact: true })).toBeVisible();
  await page.getByText("Cerrar sesión").click();
  await expect(page.getByText("Iniciar sesión")).toBeVisible();
});
