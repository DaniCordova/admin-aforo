import { bootstrapApplication } from "@angular/platform-browser";
import { Component, ChangeDetectorRef, inject } from "@angular/core";
import { FormsModule } from "@angular/forms";
import { CommonModule } from "@angular/common";
import { DragDropModule, CdkDragDrop } from "@angular/cdk/drag-drop";


@Component({
  selector: "aforo-root",
  standalone: true,
  imports: [CommonModule, FormsModule, DragDropModule],
  templateUrl: "./view.html",
})
class App {
  reject = () => false;
  cd = inject(ChangeDetectorRef);
  sidebarOpen = !matchMedia("(max-width: 760px)").matches;
  icons:Record<string,string>={dashboard:"◈",organizations:"🏢",events:"🎟",landing:"▤",promotions:"📣",users:"👥","audit-logs":"📊"};
  screens = [
    ["dashboard", "Dashboard", "dashboard:read"],
    ["organizations", "Organizaciones", "catalog:read"],
    ["events", "Eventos", "catalog:read"],
    ["landing", "Landing", "landing:read"],
    ["promotions", "Promociones", "promotions:read"],
    ["users", "Usuarios internos", "iam:read"],
    ["audit-logs", "Auditoría", "audit:read"],
  ];
  route =
    location.pathname === "/audit"
      ? "audit-logs"
      : location.pathname.slice(1) || "dashboard";
  token = "";
  get needsLink() {
    return ["activate", "reset"].includes(this.route);
  }
  readLink() {
    const raw = location.hash ? location.hash.slice(1) : history.state?.invitation;
    this.token = this.needsLink && typeof raw === "string" && /^[a-f0-9]{64}$/.test(raw) ? raw : "";
    history.replaceState(this.token ? {invitation:this.token} : null, "", location.pathname);
  }
  clearLink() {
    this.token = "";
    history.replaceState(null, "", location.pathname);
  }
  csrf = "";
  me: any;
  busy = false;
  ready = false;
  msg = "";
  error = "";
  email = "";
  password = "";
  showPwd=false;
  data: any = {};
  events: any[] = [];
  versions: any[] = [];
  sections: any[] = [];
  preview: any;
  mobile = false;
  dirty = false;
  page = 0;
  q = "";
  form: any;
  detail: any;
  filter = "";
  status = "";
  constructor() {
    matchMedia("(max-width: 760px)").addEventListener("change", ({ matches }) => {
      this.sidebarOpen = !matches;
      this.cd.markForCheck();
    });
    this.readLink();
    window.onpopstate = () => {
      if (this.dirty && !confirm("¿Descartar el borrador sin guardar?")) {
        this.path(this.route);
        return;
      }
      this.dirty = false;
      this.form = this.detail = this.preview = null;
      this.route = location.pathname.slice(1);
      this.readLink();
      this.page = 0;
      this.q = "";
      this.run(() => this.load());
    };
    window.onbeforeunload = (e) => {
      if (this.dirty) e.preventDefault();
    };
    this.run(async () => {
      await this.refresh();
      try {
        this.me = await this.api("auth/me");
      } catch (e) {
        if ((e as any).status !== 401) throw e;
      }
      if (!this.me && !["activate", "reset", "recovery"].includes(this.route))
        this.path("login");
      if (this.me) {
        this.clearLink();
        if (
          !this.screens.some((s) => s[0] === this.route) &&
          ["login", "activate", "reset", "recovery"].includes(this.route)
        )
          this.path("dashboard");
        await this.load();
      }
      this.ready = true;
    });
  }
  get title() {
    return this.screens.find((s) => s[0] === this.route)?.[1] || "Aforo";
  }
  can(p: string) {
    return this.me?.permissions.includes(p);
  }
  async run(fn: () => Promise<any>) {
    if (this.busy) return;
    this.busy = true;
    this.error = this.msg = "";
    try {
      await fn();
    } catch (x) {
      const e = x as any;
      if (this.needsLink && e.code === "INVALID_TOKEN") {
        this.password = "";
        this.clearLink();
      }
      this.error =
        (
          {
            REVISION_CONFLICT:
              "Otra persona guardó cambios. Recarga antes de continuar.",
            APP_UNAVAILABLE: "No se pudo consultar Aforo. Intenta de nuevo.",
            INVALID_LOGIN:"Correo o contraseña incorrectos.", INVALID_PASSWORD:"Revisa los requisitos de la contraseña.", INVALID_TOKEN:"Enlace inválido o vencido.",
            INVALID_INPUT:"Faltan datos obligatorios. Revisa el formulario.",
            INVALID_EMAIL:"Formato de correo inválido.",
            LAST_PLATFORM_ADMIN: "Debe permanecer un administrador activo.",
            SLOT_CONFLICT: "Posición ya reservada.",
            PROMOTION_OVERLAP:
              "El evento ya tiene una campaña en este periodo.",
          } as any
        )[e.code] ||
        "No se completó la operación. " +
          (e.code || e.message || "Revisa la conexión.");
      if (e.status === 401 && this.me) {
        this.me = null;
        this.path("login");
        this.ready = true;
        location.reload();
      }
    } finally {
      this.busy = false;
      this.cd.markForCheck();
    }
  }
  keys = new Map<string, string>();
  catalogStale = false;
  eventPage = 0;
  eventPages = 0;
  async eventList(page: number, q = "") {
    const result = await this.api(
      "events?size=50&page=" + page + "&q=" + encodeURIComponent(q),
    );
    this.catalogStale = !!result.stale;
    this.events = result.content;
    this.eventPage = page;
    this.eventPages = result.total_pages;
  }
  findEvents(page = 0) {
    this.run(() =>
      this.eventList(page, this.route === "landing" ? this.q : ""),
    );
  }
  async api(path: string, body?: any, method = body ? "POST" : "GET") {
    const dedupe =
      ["landing/publish", "promotions", "users"].includes(path) &&
      method === "POST";
    const key = dedupe ? path + JSON.stringify(body) : "";
    const id = this.keys.get(key) || crypto.randomUUID();
    if (dedupe) this.keys.set(key, id);
    const res = await fetch("/api/v1/" + path, {
      method,
      headers: {
        "Content-Type": "application/json",
        "X-CSRF-TOKEN": this.csrf,
        "Idempotency-Key": id,
      },
      body: body ? JSON.stringify(body) : undefined,
    });
    const text = await res.text();
    const result = text ? JSON.parse(text) : {};
    if (res.ok && dedupe) this.keys.delete(key);
    if (!res.ok) throw { ...result, status: res.status };
    return result;
  }
  async refresh() {
    this.csrf = (await this.api("auth/csrf")).token;
  }
  path(r: string) {
    this.route = r;
    history.pushState(null, "", "/" + r);
  }
  go(r: string) {
    if(matchMedia("(max-width: 760px)").matches) this.sidebarOpen=false;
    if (this.dirty && !confirm("¿Descartar los cambios del borrador?")) return;
    this.dirty = false;
    this.path(r);
    this.page = 0;
    this.catalogStale = false;
    this.events = [];
    this.sections = [];
    this.q =
      this.status =
      this.filter =
      this.password =
        "";
    this.form = this.detail = this.preview = null;
    this.data = {};
    this.run(() => this.load());
  }
  auth() {
    if (this.needsLink && !this.token) return;
    this.run(async () => {
      if (this.route === "recovery") {
        await this.api("auth/recovery/request", { email: this.email });
        this.msg = "Si existe una cuenta, recibirás un enlace por correo.";
        return;
      }
      if (this.route === "reset") {
        await this.api("auth/recovery/confirm", {
          token: this.token,
          password: this.password,
        });
        this.password = "";
        this.clearLink();
        this.path("login");
        return;
      }
      await (this.route === "activate"
        ? this.api("auth/activate", {
            token: this.token,
            password: this.password,
          })
        : this.api("auth/login", {
            email: this.email,
            password: this.password,
          }));
      this.password = "";
      this.clearLink();
      this.showPwd=false;
      await this.refresh();
      this.me=await this.api("auth/me");
      this.path("dashboard");
      await this.load();
    });
  }
  logout() {
    this.run(async () => {
      await this.api("auth/logout", {});
      this.dirty = false;
      location.replace("/login");
    });
  }
  async load() {
    if (!this.me) return;
    const perm = this.screens.find((s) => s[0] === this.route);
    if (!perm || !this.can(perm[2])) {
      this.route = perm ? "403" : "404";
      return;
    }
    if (this.route === "landing" || this.route === "promotions")
      await this.eventList(0);
    if (this.route === "landing") {
      this.data = await this.api("landing");
      this.versions = (await this.api("landing/versions")).content;
      this.sections = this.data.sections.map((s: any) => ({
        ...s,
        items: this.data.placements.filter((p: any) => p.section === s.key),
      }));
      this.dirty = false;
      this.preview = null;
    } else
      this.data = await this.api(
        this.route +
          (this.route === "dashboard"
            ? ""
            : "?page=" +
              this.page +
              "&q=" +
              encodeURIComponent(this.q) +
              "&status=" +
              encodeURIComponent(this.status) +
              "&city=" +
              encodeURIComponent(this.filter)),
      );
  }
  search(page = 0) {
    this.page = page;
    this.detail = null;
    this.run(() => this.load());
  }
  ref(e: any) {
    return { organization_id: e.organization_id, event_id: e.event_id };
  }
  same(a: any, b: any) {
    return a.organization_id === b.organization_id && a.event_id === b.event_id;
  }
  name(e: any) {
    return (
      this.events.find((x) => this.same(x, e))?.name ||
      e.name ||
      e.slug ||
      e.event_id
    );
  }
  url(e: any) {
    return "https://aforo.com.mx/eventos/" + encodeURIComponent(e.slug);
  }
  get choices() {
    return this.events.filter(
      (e) =>
        e.eligible &&
        e.name.toLowerCase().includes(this.q.toLowerCase()) &&
        !this.sections.some((s) => s.items.some((x: any) => this.same(e, x))),
    );
  }
  place(e: any, target: any, index: number) {
    const source = this.sections.find((s) =>
      s.items.some((x: any) => this.same(e, x)),
    );
    if (target && source !== target && target.items.length >= target.capacity) {
      this.error = "La sección está llena.";
      return;
    }
    if (source)
      source.items = source.items.filter((x: any) => !this.same(e, x));
    if (target) target.items.splice(index, 0, this.ref(e));
    this.error = "";
    this.dirty = true;
    this.preview = null;
  }
  drop(ev: CdkDragDrop<any>) {
    this.place(ev.item.data, ev.container.data, ev.currentIndex);
  }
  landing(action: string) {
    if (action === "publish" && !confirm("¿Publicar el borrador guardado?"))
      return;
    if (
      action.includes("restore") &&
      !confirm("¿Reemplazar el borrador actual?")
    )
      return;
    this.run(async () => {
      const revision = { expected_revision: this.data.revision };
      const draft = {
        ...revision,
        placements: this.sections.flatMap((s) =>
          s.items.map((e: any, i: number) => ({
            ...this.ref(e),
            section: s.key,
            position: i + 1,
          })),
        ),
      };
      if (action === "preview") {
        this.preview = await this.api("landing/preview", draft);
        return;
      }
      await this.api(
        "landing/" + action,
        action === "draft" ? draft : revision,
        action === "draft" ? "PUT" : "POST",
      );
      await this.load();
      this.msg = "Cambios guardados.";
    });
  }
  mutate(path: string, body: any, method = "POST") {
    this.run(async () => {
      await this.api(path, body, method);
      this.form = this.detail = null;
      await this.load();
      this.msg = "Operación completada.";
    });
  }
  action(e: any, action: string) {
    const rev = { expected_revision: e.revision };
    if (this.route === "users") {
      if (confirm("¿Confirmar la acción sobre " + e.full_name + "?"))
        this.mutate("users/" + e.id + "/" + action, rev);
      return;
    }
    if (action === "payment") {
      let reference = prompt("Referencia del pago recibido");
      if (reference)
        this.mutate(
          "promotions/" + e.id + "/payment",
          {
            ...rev,
            status: "PAID",
            reference,
            paid_at: new Date().toISOString(),
          },
          "PUT",
        );
      return;
    }
    const reason = prompt("El cambio puede ser inmediato. Indica el motivo");
    if (!reason) return;
    if (action === "visibility")
      this.mutate(
        "events/" + e.organization_id + "/" + e.event_id + "/visibility",
        {
          reason,
          hidden: !e.hidden,
          expected_revision: e.visibility_revision || 0,
        },
        "PUT",
      );
    else this.mutate("promotions/" + e.id + "/" + action, { ...rev, reason });
  }
  localDate(value: string) {
    return new Intl.DateTimeFormat("sv-SE", {
      timeZone: "America/Mazatlan",
      year: "numeric",
      month: "2-digit",
      day: "2-digit",
      hour: "2-digit",
      minute: "2-digit",
      hourCycle: "h23",
    })
      .format(new Date(value))
      .replace(" ", "T");
  }
  instant(value: string) {
    const date = Date.parse(value + "Z");
    const local = Date.parse(
      this.localDate(new Date(date).toISOString()) + "Z",
    );
    return new Date(2 * date - local).toISOString();
  }
  edit(e?: any) {
    this.form = e
      ? { ...e }
      : {
          role: "AUDITOR",
          origin: "EDITORIAL",
          amount: 0,
          tier: "PREMIUM",
          position: 1,
        };
    if (e && this.route === "promotions")
      for (const k of ["starts_at", "ends_at"]) {
        this.form[k] = this.localDate(e[k]);
      }
  }
  save() {
    const f = this.form;
    let body: any;
    if (this.route === "users")
      body = {
        full_name: f.full_name,
        role: f.role,
        ...(f.id ? { expected_revision: f.revision } : { email: f.email }),
      };
    else {
      const e = f.id ? f : this.events.find((x) => x.event_id === f.event_id);
      if (!e) return;
      body = {
        ...this.ref(e),
        tier: f.tier,
        origin: f.origin,
        amount: f.origin === "PAID" ? f.amount : 0,
        position: f.position,
        currency: "MXN",
        notes: f.notes,
        starts_at: this.instant(f.starts_at),
        ends_at: this.instant(f.ends_at),
        expected_revision: f.revision || 0,
      };
    }
    this.mutate(
      this.route + (f.id ? "/" + f.id : ""),
      body,
      f.id ? "PATCH" : "POST",
    );
  }
}
bootstrapApplication(App);
