// QA da spec 22 (painel): Sem acesso no design system do Otimiza (SemAcessoPage, fora da casca).
// CA22.1 (só otz-/pi/tela-entrada/sem-acesso__, host sem classe), CA22.14 (normal com e sem nome),
// CA22.15 (bloqueado), CA22.16 (conferindo: um GET só, sem botão de conferir, Sair visível, volta à
// variante certa), CA22.17 (vocabulário), CA22.18 (status, ícones, nomes).
// Ataques: eu nulo, bloqueado(), /api/eu que falha e que libera uma função, clique duplo em
// "Conferir de novo" (inclusive na referência antiga do botão), destruição com o GET em voo, nome de
// 80 caracteres com HTML e emoji, administrador (D12).
// API sempre simulada (HttpTestingController); dados sintéticos.
import { ApplicationRef, Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { Eu } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { EuService } from '../core/eu.service';
import { SemAcessoPage } from './sem-acesso.page';

@Component({ template: 'destino' })
class Destino {}

const URL_EU = '/api/eu';
const SUBTITULO = 'O que você pode ver neste painel depende das funções que o administrador liberou.';
const TEXTO_ERRO =
  'Não foi possível carregar o que você pode ver neste painel: o servidor não respondeu. Tente de novo em instantes.';

let http: HttpTestingController;

// JWT sintético com sub "u:4" (sessão de usuário do painel); a assinatura é lixo
function tokenDeUsuario(): string {
  const b64 = (o: object) => btoa(JSON.stringify(o)).replace(/=+$/, '').replace(/\+/g, '-').replace(/\//g, '_');
  return `${b64({ alg: 'HS256' })}.${b64({ sub: 'u:4' })}.assinatura-exemplo`;
}

function eu(nome = 'Ana Exemplo', permissoes: Eu['permissoes'] = {}): Eu {
  return { tipo: 'usuario', id: 4, login: 'ana.exemplo', nome, trocar_senha: false, perfil: 'ATENDIMENTO', permissoes };
}

function configurar(estado: Eu | null | 'bloqueado' = eu()): void {
  localStorage.clear();
  localStorage.setItem('assistente.token', tokenDeUsuario());
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [
      provideRouter([
        { path: '', component: Destino, pathMatch: 'full' },
        { path: 'login', component: Destino },
        { path: 'sem-acesso', component: SemAcessoPage },
      ]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
    ],
  });
  http = TestBed.inject(HttpTestingController);
  const servico = TestBed.inject(EuService);
  if (estado === 'bloqueado') {
    servico.eu.set(null);
    servico.falhou.set(true);
  } else {
    servico.eu.set(estado);
  }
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

async function abrir(): Promise<ComponentFixture<SemAcessoPage>> {
  const f = TestBed.createComponent(SemAcessoPage);
  await estabilizar(f);
  return f;
}

function botoes(f: ComponentFixture<unknown>): HTMLButtonElement[] {
  return Array.from(el(f).querySelectorAll<HTMLButtonElement>('button'));
}

function botaoPorTexto(f: ComponentFixture<unknown>, t: string): HTMLButtonElement | undefined {
  return botoes(f).find((b) => texto(b) === t);
}

function estado(f: ComponentFixture<unknown>): HTMLElement {
  const todos = el(f).querySelectorAll<HTMLElement>('.otz-estado');
  expect(todos.length, 'um único otz-estado').toBe(1);
  return todos[0];
}

function tituloDaSecao(f: ComponentFixture<unknown>): string {
  const secao = el(f).querySelector('section.otz-card')!;
  const id = secao.getAttribute('aria-labelledby')!;
  expect(id).toBe('sem-acesso-titulo');
  const alvos = el(f).querySelectorAll(`#${id}`);
  expect(alvos.length, 'id do título único').toBe(1);
  return texto(alvos[0]);
}

function pedidosEu(): TestRequest[] {
  return http.match((r) => r.method === 'GET' && r.url === URL_EU);
}

function classesForaDoDesignSystem(raiz: HTMLElement): string[] {
  const ruins: string[] = [];
  if (raiz.classList.length) ruins.push(`host: ${raiz.className}`);
  for (const e of Array.from(raiz.querySelectorAll<HTMLElement>('*'))) {
    const tag = e.tagName.toLowerCase();
    if (tag === 'ng-icon' || tag === 'hlm-spinner' || tag.startsWith('hlm-') || tag.startsWith('brn-')) ruins.push(tag);
    for (const a of Array.from(e.attributes)) if (/^(hlm|brn)/i.test(a.name)) ruins.push(`${tag}[${a.name}]`);
    for (const c of Array.from(e.classList)) if (!/^(otz-|pi$|pi-|tela-entrada|sem-acesso__)/.test(c)) ruins.push(`${tag}.${c}`);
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
  for (const t of textos) for (const re of PROIBIDOS) if (re.test(t)) ruins.push(`${re} em "${t.trim().slice(0, 120)}"`);
  return ruins;
}

function problemasDeControles(raiz: HTMLElement): string[] {
  const ruins: string[] = [];
  for (const i of Array.from(raiz.querySelectorAll('i'))) {
    if (!i.classList.contains('pi')) ruins.push(`i sem pi: ${i.outerHTML}`);
    if (i.getAttribute('aria-hidden') !== 'true') ruins.push(`ícone sem aria-hidden: ${i.outerHTML}`);
  }
  for (const c of Array.from(raiz.querySelectorAll<HTMLElement>('button, a'))) {
    if (!texto(c)) ruins.push(`sem nome: ${c.outerHTML}`);
    if (c.hidden || c.style.opacity === '0' || c.style.display === 'none') ruins.push(`escondido: ${c.outerHTML}`);
    for (const k of Array.from(c.classList)) if (/opacity-0|hidden|invisible|sr-only/.test(k)) ruins.push(`${k}: ${texto(c)}`);
  }
  return ruins;
}

afterEach(() => {
  http?.verify();
  localStorage.clear();
});

// -------------------------------------------------------------------------------------------
describe('CA22.1 Sem acesso: só design system', () => {
  it('test_ca22_1_sem_acesso_todos_os_estados', async () => {
    configurar(eu());
    const f = await abrir();
    expect(classesForaDoDesignSystem(el(f)), 'normal').toEqual([]);
    botaoPorTexto(f, 'Conferir de novo')!.click();
    await estabilizar(f);
    expect(classesForaDoDesignSystem(el(f)), 'conferindo').toEqual([]);
    pedidosEu()[0].flush(eu());
    await estabilizar(f);
    TestBed.resetTestingModule();
    configurar('bloqueado');
    expect(classesForaDoDesignSystem(el(await abrir())), 'bloqueado').toEqual([]);
    TestBed.resetTestingModule();
    configurar(null);
    expect(classesForaDoDesignSystem(el(await abrir())), 'sem eu').toEqual([]);
  });
});

// -------------------------------------------------------------------------------------------
describe('CA22.14 Sem acesso: normal e vazio', () => {
  it('test_ca22_14_com_nome', async () => {
    configurar(eu());
    const f = await abrir();
    expect(el(f).querySelectorAll('main.tela-entrada').length).toBe(1);
    expect(texto(el(f).querySelector('h1.otz-cabecalho-pagina__titulo'))).toBe('Sem acesso');
    expect(texto(el(f).querySelector('.otz-cabecalho-pagina__subtitulo'))).toBe(SUBTITULO);
    expect(el(f).querySelectorAll('h1').length).toBe(1);
    const marca = el(f).querySelector('[data-marca]')!;
    expect(texto(marca)).toBe('Assistente');
    expect(marca.classList.contains('otz-secao__titulo')).toBe(true);
    expect(tituloDaSecao(f)).toBe('Nenhuma função liberada');
    const e = estado(f);
    expect(e.getAttribute('role')).toBe('status');
    expect(e.hasAttribute('aria-busy')).toBe(false);
    const img = e.querySelector<HTMLImageElement>('img.otz-estado__ilustracao')!;
    expect(img.getAttribute('src')).toMatch(/otz\/ilustracoes\/padlock\.svg$/);
    expect(img.getAttribute('alt')).toBe('');
    expect(texto(e.querySelector('p.otz-estado__titulo'))).toBe('Nenhuma função liberada');
    expect(texto(e.querySelector('p.otz-estado__texto'))).toBe(
      'Ana Exemplo, nenhuma função deste painel foi liberada para você. Peça ao administrador para liberar o que você precisa e confira de novo.',
    );
    const bs = botoes(f);
    expect(bs.map(texto)).toEqual(['Sair', 'Conferir de novo']);
    for (const b of bs) expect(b.type).toBe('button');
    expect(bs[0].classList.contains('otz-botao--secundario')).toBe(true);
    expect(bs[0].querySelector('i.pi.pi-sign-out[aria-hidden="true"]')).not.toBeNull();
    expect(bs[0].closest('.otz-secao__cabecalho')).not.toBeNull();
    expect(bs[1].classList.contains('otz-botao')).toBe(true);
    expect(bs[1].classList.contains('otz-botao--secundario')).toBe(false);
    expect(bs[1].querySelector('i.pi.pi-refresh[aria-hidden="true"]')).not.toBeNull();
    expect(e.contains(bs[1])).toBe(true);
  });

  it('test_ca22_14_sem_eu: texto sem nome', async () => {
    configurar(null);
    const f = await abrir();
    expect(tituloDaSecao(f)).toBe('Nenhuma função liberada');
    expect(texto(estado(f).querySelector('p.otz-estado__texto'))).toBe(
      'Nenhuma função deste painel foi liberada para você. Peça ao administrador para liberar o que você precisa e confira de novo.',
    );
    expect(texto(estado(f))).not.toMatch(/^,|null|undefined/);
    expect(botoes(f).map(texto)).toEqual(['Sair', 'Conferir de novo']);
  });

  it('test_ca22_14_nome_de_80_com_html_e_emoji_aparece_como_texto', async () => {
    const nome = ('<b>x</b><img src=x onerror=alert(1)> Ana 🌸 ' + 'n'.repeat(80)).slice(0, 80);
    expect(nome.length).toBe(80);
    configurar(eu(nome));
    const f = await abrir();
    expect(texto(estado(f).querySelector('p.otz-estado__texto'))).toContain(`${nome}, nenhuma função`);
    expect(el(f).querySelector('b, script')).toBeNull();
    expect(el(f).querySelectorAll('img').length).toBe(1);
    for (const i of Array.from(el(f).querySelectorAll('i'))) expect(i.classList.contains('pi')).toBe(true);
  });

  it('test_ca22_14_administrador_D12: texto com "Administrador"', async () => {
    configurar({ tipo: 'master', id: null, login: null, nome: 'Administrador', trocar_senha: false, permissoes: {} });
    const f = await abrir();
    expect(texto(estado(f).querySelector('p.otz-estado__texto'))).toMatch(/^Administrador, nenhuma função/);
  });

  it('test_ca22_14_sair_limpa_a_sessao_e_vai_ao_login', async () => {
    configurar(eu());
    const f = await abrir();
    botaoPorTexto(f, 'Sair')!.click();
    await estabilizar(f, 4);
    expect(localStorage.getItem('assistente.token')).toBeNull();
    expect(TestBed.inject(EuService).eu()).toBeNull();
    expect(TestBed.inject(Router).url).toBe('/login');
    expect(pedidosEu().length).toBe(0);
  });
});

// -------------------------------------------------------------------------------------------
describe('CA22.15 Sem acesso: permissões indisponíveis', () => {
  it('test_ca22_15_bloqueado', async () => {
    configurar('bloqueado');
    expect(TestBed.inject(EuService).bloqueado()).toBe(true);
    const f = await abrir();
    expect(texto(el(f).querySelector('h1'))).toBe('Sem acesso');
    expect(texto(el(f).querySelector('.otz-cabecalho-pagina__subtitulo'))).toBe(SUBTITULO);
    expect(tituloDaSecao(f)).toBe('Permissões indisponíveis');
    const e = estado(f);
    expect(e.getAttribute('role')).toBe('alert');
    expect(e.getAttribute('data-erro')).toBe('eu');
    const img = e.querySelector('img.otz-estado__ilustracao')!;
    expect(img.getAttribute('src')).toMatch(/generic-system-error\.svg$/);
    expect(img.getAttribute('alt')).toBe('');
    expect(texto(e.querySelector('p.otz-estado__texto'))).toBe(TEXTO_ERRO);
    expect(botoes(f).map(texto)).toEqual(['Sair', 'Tentar de novo']);
    const tentar = botaoPorTexto(f, 'Tentar de novo')!;
    expect(tentar.classList.contains('otz-botao')).toBe(true);
    expect(tentar.classList.contains('otz-botao--secundario')).toBe(true);
    expect(tentar.querySelector('i.pi.pi-refresh[aria-hidden="true"]')).not.toBeNull();
    // Não há "Nenhuma função liberada" junto
    expect(el(f).textContent).not.toContain('Nenhuma função liberada');
  });
});

// -------------------------------------------------------------------------------------------
describe('CA22.16 Sem acesso: conferindo', () => {
  function verificarConferindo(f: ComponentFixture<unknown>): void {
    expect(tituloDaSecao(f)).toBe('Conferindo suas permissões');
    const e = estado(f);
    expect(e.getAttribute('role')).toBe('status');
    expect(e.getAttribute('aria-busy')).toBe('true');
    const img = e.querySelector('img.otz-estado__ilustracao')!;
    expect(img.getAttribute('src')).toMatch(/wait\.svg$/);
    expect(img.getAttribute('alt')).toBe('');
    expect(e.querySelectorAll('.otz-esqueleto').length).toBeGreaterThan(0);
    expect(botoes(f).map(texto)).toEqual(['Sair']);
    expect(el(f).textContent).not.toMatch(/Conferir de novo|Tentar de novo|Nenhuma função liberada|Permissões indisponíveis/);
  }

  it('test_ca22_16_um_get_so_com_clique_duplo_e_referencia_antiga', async () => {
    configurar(eu());
    const f = await abrir();
    const conferir = botaoPorTexto(f, 'Conferir de novo')!;
    conferir.click();
    conferir.click();
    await estabilizar(f);
    // A referência antiga (fora do DOM) clicada de novo não pede outro
    conferir.click();
    await estabilizar(f);
    const reqs = pedidosEu();
    expect(reqs.length).toBe(1);
    verificarConferindo(f);
    reqs[0].flush(eu());
    await estabilizar(f, 5);
  });

  it('test_ca22_16_sem_permissao_nova: volta à variante normal e navega para /', async () => {
    configurar(eu());
    const f = await abrir();
    const router = TestBed.inject(Router);
    const nav = vi.spyOn(router, 'navigateByUrl');
    botaoPorTexto(f, 'Conferir de novo')!.click();
    await estabilizar(f);
    verificarConferindo(f);
    pedidosEu()[0].flush(eu());
    await estabilizar(f, 5);
    expect(nav).toHaveBeenCalledWith('/');
    expect(tituloDaSecao(f)).toBe('Nenhuma função liberada');
    expect(botoes(f).map(texto)).toEqual(['Sair', 'Conferir de novo']);
    expect(estado(f).hasAttribute('aria-busy')).toBe(false);
  });

  it('test_ca22_16_falha_no_conferir: vai para a variante de erro', async () => {
    configurar(eu());
    const f = await abrir();
    botaoPorTexto(f, 'Conferir de novo')!.click();
    await estabilizar(f);
    pedidosEu()[0].flush({ detail: 'x' }, { status: 500, statusText: 'x' });
    await estabilizar(f, 5);
    expect(TestBed.inject(EuService).bloqueado()).toBe(true);
    expect(tituloDaSecao(f)).toBe('Permissões indisponíveis');
    expect(estado(f).getAttribute('data-erro')).toBe('eu');
    expect(botoes(f).map(texto)).toEqual(['Sair', 'Tentar de novo']);
  });

  it('test_ca22_16_falha_de_rede_e_resposta_que_nao_e_objeto', async () => {
    configurar(eu());
    const f = await abrir();
    botaoPorTexto(f, 'Conferir de novo')!.click();
    await estabilizar(f);
    pedidosEu()[0].error(new ProgressEvent('error'), { status: 0, statusText: 'x' });
    await estabilizar(f, 5);
    expect(tituloDaSecao(f)).toBe('Permissões indisponíveis');
    botaoPorTexto(f, 'Tentar de novo')!.click();
    await estabilizar(f);
    verificarConferindo(f);
    pedidosEu()[0].flush([] as unknown as Eu);
    await estabilizar(f, 5);
    expect(tituloDaSecao(f)).toBe('Permissões indisponíveis');
  });

  it('test_ca22_16_tentar_de_novo_que_libera_uma_funcao: navega para /', async () => {
    configurar('bloqueado');
    const f = await abrir();
    const router = TestBed.inject(Router);
    const nav = vi.spyOn(router, 'navigateByUrl');
    botaoPorTexto(f, 'Tentar de novo')!.click();
    await estabilizar(f);
    verificarConferindo(f);
    pedidosEu()[0].flush(eu('Ana Exemplo', { numeros: 'ver' }));
    await estabilizar(f, 5);
    expect(nav).toHaveBeenCalledWith('/');
    expect(TestBed.inject(EuService).eu()?.permissoes).toEqual({ numeros: 'ver' });
    expect(router.url).toBe('/');
    // O "Conferindo" não fica preso
    expect(el(f).textContent).not.toContain('Conferindo suas permissões');
  });

  it('test_ca22_16_sair_durante_o_conferindo', async () => {
    configurar(eu());
    // Pela rota: o Sair navega e o outlet destrói a tela, como no app
    const h = await RouterTestingHarness.create();
    await h.navigateByUrl('/sem-acesso', SemAcessoPage);
    const raiz = () => h.routeNativeElement as HTMLElement;
    const porTexto = (t: string) => Array.from(raiz().querySelectorAll<HTMLButtonElement>('button')).find((b) => texto(b) === t);
    const sair = porTexto('Sair')!;
    porTexto('Conferir de novo')!.click();
    await estabilizar(h.fixture);
    expect(texto(raiz())).toContain('Conferindo suas permissões');
    // A referência guardada do Sair continua no DOM (decisão 10)
    expect(sair.isConnected).toBe(true);
    sair.click();
    await estabilizar(h.fixture, 4);
    expect(localStorage.getItem('assistente.token')).toBeNull();
    expect(TestBed.inject(Router).url).toBe('/login');
    // A resposta que chega depois de sair não navega para /
    const nav = vi.spyOn(TestBed.inject(Router), 'navigateByUrl');
    for (const r of pedidosEu()) if (!r.cancelled) r.flush(eu());
    await estabilizar(h.fixture, 4);
    expect(nav).not.toHaveBeenCalled();
    expect(TestBed.inject(Router).url).toBe('/login');
  });

  it('test_ca22_16_destruir_com_o_get_em_voo: não navega nem lança', async () => {
    configurar(eu());
    const f = await abrir();
    botaoPorTexto(f, 'Conferir de novo')!.click();
    await estabilizar(f);
    const nav = vi.spyOn(TestBed.inject(Router), 'navigateByUrl');
    f.destroy();
    const reqs = pedidosEu();
    expect(() => reqs.forEach((r) => !r.cancelled && r.flush(eu()))).not.toThrow();
    for (let i = 0; i < 4; i++) await new Promise((r) => setTimeout(r, 0));
    expect(nav).not.toHaveBeenCalled();
    // O serviço não fica preso em "carregando"
    expect(TestBed.inject(EuService).carregando()).toBe(false);
  });

  it('test_ca22_16_get_ja_em_voo_pelo_guard: o conferir espera o mesmo pedido', async () => {
    configurar(eu());
    TestBed.inject(EuService).carregar().subscribe();
    const f = await abrir();
    botaoPorTexto(f, 'Conferir de novo')!.click();
    await estabilizar(f);
    const reqs = pedidosEu();
    expect(reqs.length).toBe(1);
    verificarConferindo(f);
    reqs[0].flush(eu());
    await estabilizar(f, 5);
    expect(tituloDaSecao(f)).toBe('Nenhuma função liberada');
  });
});

// -------------------------------------------------------------------------------------------
describe('CA22.17 e CA22.18 Sem acesso', () => {
  it('test_ca22_17_vocabulario_e_test_ca22_18_controles_em_todos_os_estados', async () => {
    for (const [nome, est] of [
      ['com nome', eu()],
      ['sem eu', null],
      ['bloqueado', 'bloqueado'],
    ] as const) {
      TestBed.resetTestingModule();
      configurar(est);
      const f = await abrir();
      expect(vocabularioRuim(el(f)), nome).toEqual([]);
      expect(problemasDeControles(el(f)), nome).toEqual([]);
      for (const img of Array.from(el(f).querySelectorAll('img'))) expect(img.getAttribute('alt'), nome).toBe('');
      const conferir = botoes(f).find((b) => /de novo/.test(texto(b)))!;
      conferir.click();
      await estabilizar(f);
      expect(vocabularioRuim(el(f)), `${nome} conferindo`).toEqual([]);
      expect(problemasDeControles(el(f)), `${nome} conferindo`).toEqual([]);
      for (const s of Array.from(el(f).querySelectorAll('.otz-estado'))) expect(texto(s)).not.toBe('');
      pedidosEu()[0].flush(est === 'bloqueado' || est === null ? eu() : est);
      await estabilizar(f, 4);
      f.destroy();
    }
  });

  it('test_ca22_17_token_nao_aparece_no_dom', async () => {
    configurar(eu());
    const f = await abrir();
    const token = localStorage.getItem('assistente.token')!;
    expect(el(f).innerHTML).not.toContain(token);
    expect(el(f).innerHTML).not.toContain('assinatura-exemplo');
  });
});
