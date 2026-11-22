"""Smoke do painel pelo Caddy da homologacao, com navegador (spec 18e, CA18.49), no PC: usa o Edge instalado (playwright,
channel msedge). Pre-requisito: a vps-falsa de pe com o Java no ar (depois da ida). Screenshots em evidencias/ (fora do git).
    python smoke_painel.py [senha-sintetica]"""
import sys
from pathlib import Path

from playwright.sync_api import sync_playwright

AQUI = Path(__file__).resolve().parent
SAIDA = AQUI / "evidencias"
SENHA = sys.argv[1] if len(sys.argv) > 1 else next(
    l.split("=", 1)[1] for l in (AQUI / "homolog.env").read_text().splitlines() if l.startswith("ADMIN_PASSWORD="))
BASE = "http://painel.homolog:19880"


def main():
    SAIDA.mkdir(exist_ok=True)
    with sync_playwright() as p:
        nav = p.chromium.launch(channel="msedge", args=["--host-resolver-rules=MAP painel.homolog 127.0.0.1"])
        pag = nav.new_page(viewport={"width": 1366, "height": 800})
        erros = []
        pag.on("pageerror", lambda e: erros.append(str(e)))
        pag.on("response", lambda r: print("  resp", r.status, r.url.split("19880")[-1]) if "/api/" in r.url else None)
        pag.goto(BASE + "/admin/entrar", wait_until="networkidle")
        pag.screenshot(path=str(SAIDA / "01-entrar.png"))
        campo = pag.locator("input[type=password]").first
        campo.fill(SENHA)
        pag.on("console", lambda m: print("  console", m.type, m.text[:150]))
        campo.press("Enter")
        pag.wait_for_timeout(800)
        admin = pag.get_by_role("button", name="Entrar como administrador")
        if admin.count():  # o painel abriu o formulario de usuario: a senha do dono entra pelo botao de administrador
            pag.locator("input[type=password]").first.fill(SENHA)
            admin.click()
        pag.wait_for_load_state("networkidle")
        pag.wait_for_timeout(1500)
        pag.screenshot(path=str(SAIDA / "02-depois-do-login.png"))
        for nome, rota in (("03-conversas", "/admin/conversas"), ("04-numeros", "/admin/numeros"),
                           ("05-agentes", "/admin/agentes"), ("06-logs", "/admin/logs")):
            pag.goto(BASE + rota, wait_until="networkidle")
            pag.wait_for_timeout(1200)
            pag.screenshot(path=str(SAIDA / f"{nome}.png"))
            print(nome, pag.url, "|", pag.inner_text("body")[:120].replace("\n", " "))
        nav.close()
    print("erros de pagina:", erros or "nenhum")


if __name__ == "__main__":
    main()
