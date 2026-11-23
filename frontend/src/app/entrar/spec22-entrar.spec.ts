// QA da spec 22 (painel): Entrar pelo outro painel no design system do Otimiza (EntrarPage).
// CA22.1 (só otz-/pi/tela-entrada/entrar__, host sem classe), CA22.8 (espera com região viva, tag
// "Entrando", sem campo nem botão, passe fora do DOM/URL/histórico, sucesso e falha), CA22.17
// (vocabulário, passe e token fora do DOM), CA22.18 (status com texto, ícones aria-hidden).
// Ataques: pedido pendurado (sem resposta), fragmento sem passe, passe com HTML e com espaços,
// passe repetido no fragmento, destruição com o pedido em voo, falhas 401/429/500/rede.
// API sempre simulada (HttpTestingController); dados sintéticos.
import { ApplicationRef, Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { authInterceptor } from '../core/auth.interceptor';
import { URL_TROCAR_PASSE } from '../core/auth.service';
import { EntrarPage } from './entrar.page';

@Component({ template: 'destino' })
class Destino {}

const PASSE = 'passe-exemplo-<b>x</b>-abc123';

let http: HttpTestingController;

function futuro(ms = 3_600_000): string {
  return new Date(Date.now() + ms).toISOString();
}

function configurar(fragmento: string): void {
  localStorage.clear();
  window.history.replaceState(null, '', `/entrar${fragmento}`);
  TestBed.configureTestingModule({
    providers: [
      provideRouter([
        { path: 'entrar', component: EntrarPage },
        { path: 'login', component: Destino },
        { path: '', component: Destino, pathMatch: 'full' },
      ]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
    ],
  });
  http = TestBed.inject(HttpTestingController);
}

async function estabilizar(f: ComponentFixture<unknown>, voltas = 3): Promise<void> {
  const app = TestBed.inject(ApplicationRef);
  for (let i = 0; i < voltas; i++) {
    f.detectChanges();
    app.tick();
    await new Promise((r) => setTimeout(r, 0));
  }
  f.detectChanges();
}

function el(f: ComponentFixture<unknown>): HTMLElement {
  return f.nativeElement as HTMLElement;
}

function texto(e: Element | null | undefined): string {
  return (e?.textContent ?? '').replace(/\s+/g, ' ').trim();
}

async function abrir(): Promise<ComponentFixture<EntrarPage>> {
  const f = TestBed.createComponent(EntrarPage);
  await estabilizar(f);
  return f;
}

function pedido(): TestRequest {
  return http.expectOne(URL_TROCAR_PASSE);
}

function classesForaDoDesignSystem(raiz: HTMLElement): string[] {
  const ruins: string[] = [];
  if (raiz.classList.length) ruins.push(`host: ${raiz.className}`);
  for (const e of Array.from(raiz.querySelectorAll<HTMLElement>('*'))) {
    const tag = e.tagName.toLowerCase();
    if (tag === 'ng-icon' || tag === 'hlm-spinner' || tag.startsWith('hlm-') || tag.startsWith('brn-')) ruins.push(tag);
    for (const a of Array.from(e.attributes)) if (/^(hlm|brn)/i.test(a.name)) ruins.push(`${tag}[${a.name}]`);
    for (const c of Array.from(e.classList)) if (!/^(otz-|pi$|pi-|tela-entrada|entrar__)/.test(c)) ruins.push(`${tag}.${c}`);
  }
  return ruins;
}

const PROIBIDOS = [/assistente/i, /\bbot\b/i, /evolution|manager/i, /[A-Z]+_[A-Z_]+/, /\.env\b/];

function vocabularioRuim(raiz: HTMLElement): string[] {
  const clone = raiz.cloneNode(true) as HTMLElement;
  clone.querySelectorAll('[data-marca]').forEach((e) => e.remove());
  const textos = [clone.textContent ?? ''];
  for (const e of Array.from(clone.querySelectorAll('*'))) {
    for (const a of ['title', 'aria-label', 'placeholder', 'alt']) {
      const v = e.getAttribute(a);
      if (v) textos.push(v);
    }
  }
  const ruins: string[] = [];
  for (const t of textos) for (const re of PROIBIDOS) if (re.test(t)) ruins.push(`${re} em "${t.trim()}"`);
  return ruins;
}

function noDom(raiz: HTMLElement, segredo: string): boolean {
  if ((raiz.textContent ?? '').includes(segredo)) return true;
  return [raiz, ...Array.from(raiz.querySelectorAll('*'))].some((e) =>
    Array.from(e.attributes).some((a) => a.value.includes(segredo)),
  );
}

afterEach(() => {
  http?.verify();
  localStorage.clear();
  window.history.replaceState(null, '', '/');
});

describe('CA22.1 Entrar: só design system', () => {
  it('test_ca22_1_entrar_espera: sem hlm/brn/ng-icon/hlm-spinner, host sem classe', async () => {
    configurar(`#passe=${PASSE}`);
    const f = await abrir();
    pedido();
    expect(classesForaDoDesignSystem(el(f))).toEqual([]);
    expect(el(f).querySelector('[class*="ng-"]')).toBeNull();
  });
});

describe('CA22.8 Entrar: espera', () => {
  it('test_ca22_8_pedido_pendurado_mostra_a_espera', async () => {
    configurar(`#passe=${PASSE}`);
    const f = await abrir();
    const req = pedido();
    expect(req.request.body).toEqual({ passe: PASSE });
    // Muitas voltas sem resposta: a tela continua na espera e não navega
    await estabilizar(f, 10);
    expect(el(f).querySelectorAll('main.tela-entrada').length).toBe(1);
    expect(texto(el(f).querySelector('h1.otz-cabecalho-pagina__titulo'))).toBe('Entrar pelo outro painel');
    expect(texto(el(f).querySelector('.otz-cabecalho-pagina__subtitulo'))).toBe(
      'Você chega aqui pelo link do outro painel e entra sem digitar a senha.',
    );
    const secao = el(f).querySelector('section.otz-card')!;
    expect(secao.getAttribute('aria-labelledby')).toBe('entrar-marca');
    const marca = el(f).querySelector('#entrar-marca')!;
    expect(marca.hasAttribute('data-marca')).toBe(true);
    expect(marca.classList.contains('otz-secao__titulo')).toBe(true);
    expect(texto(marca)).toBe('Assistente');
    const tag = el(f).querySelector('.otz-tag')!;
    expect(texto(tag)).toBe('Entrando');
    expect(tag.classList.contains('otz-tag--andamento')).toBe(true);
    expect(tag.classList.contains('otz-tag--pequena')).toBe(true);
    expect(tag.querySelector('i.pi.pi-spinner[aria-hidden="true"]')).not.toBeNull();
    const estado = el(f).querySelector('div.otz-estado')!;
    expect(estado.getAttribute('role')).toBe('status');
    expect(estado.getAttribute('aria-busy')).toBe('true');
    expect(estado.querySelector('i.pi.pi-spin.pi-spinner[aria-hidden="true"]')).not.toBeNull();
    expect(texto(estado.querySelector('p.otz-estado__texto'))).toBe('Entrando pelo outro painel…');
    expect(el(f).querySelectorAll('input, button, a, select, textarea, form').length).toBe(0);
    expect(TestBed.inject(Router).navigated).toBe(false);
    req.flush({ token: 'tok-exemplo', expira_em: futuro() });
    await estabilizar(f);
  });

  it('test_ca22_8_passe_fora_do_dom_url_e_historico', async () => {
    configurar(`#passe=${encodeURIComponent(PASSE)}&outro=1`);
    const f = await abrir();
    const req = pedido();
    expect(req.request.body).toEqual({ passe: PASSE });
    expect(noDom(el(f), PASSE)).toBe(false);
    expect(noDom(el(f), 'abc123')).toBe(false);
    expect(el(f).querySelector('b')).toBeNull();
    expect(window.location.href).not.toContain('passe');
    expect(window.location.hash).toBe('');
    expect(JSON.stringify(window.history.state ?? null)).not.toContain('abc123');
    expect(req.request.headers.has('Authorization')).toBe(false);
    req.flush({ token: 'tok-exemplo-secreto', expira_em: futuro() });
    await estabilizar(f);
    expect(noDom(el(f), 'tok-exemplo-secreto')).toBe(false);
  });

  it('test_ca22_8_sucesso_vai_para_a_raiz', async () => {
    configurar(`#passe=${PASSE}`);
    const f = await abrir();
    pedido().flush({ token: 'tok-exemplo', expira_em: futuro() });
    await estabilizar(f, 5);
    expect(TestBed.inject(Router).url).toBe('/');
    expect(localStorage.getItem('assistente.token')).toBe('tok-exemplo');
  });

  for (const [nome, status] of [
    ['401', 401],
    ['429', 429],
    ['500', 500],
    ['rede', 0],
  ] as const) {
    it(`test_ca22_8_falha_${nome}_vai_ao_login_com_motivo`, async () => {
      configurar(`#passe=${PASSE}`);
      const f = await abrir();
      const req = pedido();
      if (status === 0) req.error(new ProgressEvent('error'), { status: 0, statusText: 'x' });
      else req.flush({ detail: 'Passe inválido' }, { status, statusText: 'x' });
      await estabilizar(f, 5);
      expect(TestBed.inject(Router).url).toBe('/login?motivo=outro-painel');
      expect(localStorage.getItem('assistente.token')).toBeNull();
    });
  }

  for (const [nome, fragmento] of [
    ['sem fragmento', ''],
    ['fragmento vazio', '#'],
    ['passe vazio', '#passe='],
    ['passe só espaços', '#passe=%20%20%20'],
    ['outro parâmetro', '#token=abc'],
  ] as const) {
    it(`test_ca22_8_sem_passe (${nome}): sem pedido e vai ao login com motivo`, async () => {
      configurar(fragmento);
      const f = await abrir();
      await estabilizar(f, 5);
      http.expectNone(URL_TROCAR_PASSE);
      expect(TestBed.inject(Router).url).toBe('/login?motivo=outro-painel');
    });
  }

  it('test_ca22_8_destruir_com_o_pedido_em_voo_nao_quebra', async () => {
    configurar(`#passe=${PASSE}`);
    const f = await abrir();
    const req = pedido();
    f.destroy();
    expect(() => req.flush({ token: 'tok-exemplo', expira_em: futuro() })).not.toThrow();
    for (let i = 0; i < 4; i++) await new Promise((r) => setTimeout(r, 0));
  });
});

describe('CA22.17 e CA22.18 Entrar', () => {
  it('test_ca22_17_vocabulario_e_test_ca22_18_status_com_texto', async () => {
    configurar(`#passe=${PASSE}`);
    const f = await abrir();
    const req = pedido();
    expect(vocabularioRuim(el(f))).toEqual([]);
    for (const i of Array.from(el(f).querySelectorAll('i'))) {
      expect(i.classList.contains('pi'), i.outerHTML).toBe(true);
      expect(i.getAttribute('aria-hidden'), i.outerHTML).toBe('true');
    }
    for (const s of Array.from(el(f).querySelectorAll('.otz-tag, .otz-estado'))) expect(texto(s)).not.toBe('');
    // A região viva não depende do ícone: o texto está nela
    expect(texto(el(f).querySelector('[role="status"]'))).toBe('Entrando pelo outro painel…');
    req.flush({ token: 'tok-exemplo', expira_em: futuro() });
    await estabilizar(f);
  });
});
