// QA da spec 21 (painel): Aguardando colaborador no design system do Otimiza (AguardandoPage).
// CA21.1 (só otz-/pi/aguardando__, host sem classe), CA21.9 (fila: "Na fila" com a contagem, ajudas,
// cartões na ordem do servidor, link só no nome, realertas, prazo com ícone e "Esperando há"),
// CA21.10 (carregando, vazio, erro, polling silencioso que recalcula a espera, "Como funciona" depois
// da fila em todos os estados), CA21.18 a CA21.20 (vocabulário, ícones, só-ícone).
// Ataques: desde inválido, no futuro e vazio; alertas_enviados 0, 1 e 3; última mensagem null e '';
// telefone sem 55, com 12 dígitos e jid; texto hostil (HTML, RTL, emoji) no nome, motivo e mensagem;
// resposta que não é lista; polling com erro no meio (a lista fica); resposta atrasada.
// API sempre simulada (HttpTestingController); relógio falso só para Date e setInterval.
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { provideSpartanHlm } from '@spartan-ng/helm/utils';
import { ClienteAguardando } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { EuService } from '../core/eu.service';
import { TEXTOS, textoDe } from '../shared/ajuda/textos';
import { AguardandoPage } from './aguardando.page';
import { AguardandoService } from './aguardando.service';
import { INTERVALO_ATENDIMENTO_MS } from './atendimento.service';

@Component({ template: '' })
class Vazio {}

const URL = '/api/atendimento/aguardando';
const HOSTIL = '<img src=x onerror=alert(1)><b>negrito</b> مرحبا 🌸';
// 16/10/2026 14:30 na hora local do processo
const AGORA = new Date(2026, 9, 16, 14, 30, 0);

function cliente(id: number, extra: Partial<ClienteAguardando> = {}): ClienteAguardando {
  return {
    conversa_id: id,
    numero_id: 2,
    numero_apelido: 'Loja Exemplo',
    nome: 'Ana Exemplo',
    telefone: '5511900000001',
    motivo: 'Pedido de reembolso',
    desde: '2026-10-16T14:05:00',
    alertas_enviados: 0,
    ultima_mensagem: 'Quero falar com alguém',
    ...extra,
  };
}

let http: HttpTestingController;

function el(f: ComponentFixture<unknown>): HTMLElement {
  return f.nativeElement as HTMLElement;
}

function texto(e: Element | null | undefined): string {
  return (e?.textContent ?? '').replace(/\s+/g, ' ').trim();
}

async function bombear(f: ComponentFixture<unknown>, vezes = 3): Promise<void> {
  for (let i = 0; i < vezes; i++) {
    f.detectChanges();
    await new Promise((r) => setTimeout(r, 0));
  }
  f.detectChanges();
}

function pedido(): TestRequest {
  return http.expectOne((r) => r.method === 'GET' && r.url === URL);
}

async function abrir(lista: unknown = [cliente(1)]): Promise<ComponentFixture<AguardandoPage>> {
  const f = TestBed.createComponent(AguardandoPage);
  await bombear(f);
  pedido().flush(lista as ClienteAguardando[]);
  await bombear(f);
  return f;
}

function cartoes(f: ComponentFixture<unknown>): HTMLElement[] {
  return Array.from(el(f).querySelectorAll<HTMLElement>('ul[aria-label="Clientes aguardando"] > li'));
}

function estado(f: ComponentFixture<unknown>): HTMLElement | null {
  return el(f).querySelector<HTMLElement>('section[aria-label="Clientes aguardando"] .otz-estado');
}

function foraDaAjuda(raiz: HTMLElement): Element[] {
  return Array.from(raiz.querySelectorAll('*')).filter((e) => !e.closest('app-ajuda, app-como-funciona, app-apoio'));
}

function conferirClasses(f: ComponentFixture<unknown>): void {
  const raiz = el(f);
  expect(raiz.getAttribute('class') ?? '', 'host').toBe('');
  for (const e of foraDaAjuda(raiz)) {
    for (const c of Array.from(e.classList)) expect(/^(otz-|pi$|pi-|aguardando__|atualizacao__)/.test(c), `${e.tagName}.${c}`).toBe(true);
    for (const a of Array.from(e.attributes)) expect(/^(hlm|brn)/i.test(a.name), `${e.tagName}[${a.name}]`).toBe(false);
  }
  expect(foraDaAjuda(raiz).filter((e) => /^(NG-ICON|HLM-SPINNER)$/.test(e.tagName))).toEqual([]);
}

const PROIBIDAS: RegExp[] = [/atendentes?/i, /assistente/i, /vendedor/i, /\bbot\b/i, /evolution|manager/i, /[A-Z]+_[A-Z_]+/];

function vocabulario(raiz: HTMLElement): string[] {
  const achados: string[] = [];
  const pedacos = [raiz.textContent ?? ''];
  for (const e of Array.from(raiz.querySelectorAll('*'))) {
    for (const a of ['title', 'aria-label', 'placeholder', 'alt']) {
      const v = e.getAttribute(a);
      if (v) pedacos.push(v);
    }
  }
  for (const p of pedacos) for (const r of PROIBIDAS) if (r.test(p)) achados.push(`${r}: ${p.slice(0, 120)}`);
  return achados;
}

function comoFuncionaDepoisDe(f: ComponentFixture<unknown>, antes: Element): boolean {
  const cf = el(f).querySelector('app-como-funciona');
  if (!cf) return false;
  return !!(antes.compareDocumentPosition(cf) & Node.DOCUMENT_POSITION_FOLLOWING);
}

beforeEach(() => {
  vi.useFakeTimers({ toFake: ['Date', 'setInterval', 'clearInterval'] });
  vi.setSystemTime(AGORA);
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: '**', component: Vazio }]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      provideSpartanHlm(),
    ],
  });
  http = TestBed.inject(HttpTestingController);
  TestBed.inject(EuService).definirMaster();
  TestBed.inject(AguardandoService).acompanhar(false);
});

afterEach(() => {
  vi.useRealTimers();
  vi.restoreAllMocks();
  localStorage.clear();
});

// -------------------------------------------------------------------------------------------
describe('CA21.1 aguardando: só o design system', () => {
  it('test_ca21_1_aguardando: normal, carregando, vazio e erro sem hlm/brn/ng-icon, host sem classe', async () => {
    let f = TestBed.createComponent(AguardandoPage);
    await bombear(f);
    conferirClasses(f);
    pedido().flush([cliente(1, { alertas_enviados: 2 }), cliente(2, { nome: null, ultima_mensagem: null })]);
    await bombear(f);
    expect(cartoes(f).length).toBe(2);
    conferirClasses(f);
    f.destroy();
    f = await abrir([]);
    conferirClasses(f);
    f.destroy();
    f = TestBed.createComponent(AguardandoPage);
    await bombear(f);
    pedido().flush({ detail: 'x' }, { status: 500, statusText: 'x' });
    await bombear(f);
    conferirClasses(f);
    f.destroy();
  });
});

// -------------------------------------------------------------------------------------------
describe('CA21.9 aguardando: a fila', () => {
  it('test_ca21_9_na_fila_e_contagem: h2 "Na fila" com "1 cliente" e "3 clientes"', async () => {
    let f = await abrir([cliente(1)]);
    const secao = el(f).querySelector<HTMLElement>('section.otz-card[aria-labelledby]')!;
    const h2 = document.getElementById(secao.getAttribute('aria-labelledby')!)!;
    expect(h2.tagName).toBe('H2');
    expect(texto(h2)).toBe('Na fila');
    const tag = secao.querySelector('.otz-secao__contadores .otz-tag')!;
    expect(tag.classList.contains('otz-tag--neutra')).toBe(true);
    expect(texto(tag)).toBe('1 cliente');
    f.destroy();
    f = await abrir([cliente(1), cliente(2), cliente(3)]);
    expect(texto(el(f).querySelector('.otz-secao__contadores .otz-tag'))).toBe('3 clientes');
    f.destroy();
  });

  it('test_ca21_9_ajudas: aguardando.tempo e aguardando.realerta com rótulo', async () => {
    const f = await abrir();
    for (const chave of ['aguardando.tempo', 'aguardando.realerta']) {
      expect(el(f).querySelector(`app-ajuda[data-ajuda="${chave}"]`), chave).not.toBeNull();
    }
    f.destroy();
  });

  it('test_ca21_9_ordem_do_servidor: os cartões seguem a ordem da resposta (sem reordenar)', async () => {
    const f = await abrir([
      cliente(9, { nome: 'Carla', desde: '2026-10-16T14:29:00' }),
      cliente(3, { nome: 'Bruno Teste', desde: '2026-10-16T10:00:00' }),
      cliente(5, { nome: 'Ana Exemplo', desde: '2026-10-16T12:00:00' }),
    ]);
    expect(cartoes(f).map((c) => texto(c.querySelector('h3')).split(' (')[0])).toEqual(['Carla', 'Bruno Teste', 'Ana Exemplo']);
    for (const c of cartoes(f)) expect(c.classList.contains('otz-card-tarefa')).toBe(true);
    f.destroy();
  });

  it('test_ca21_9_link_so_no_nome: h3 > a para /atendimento/:id, nome acessível = cliente, sem aria-label', async () => {
    const f = await abrir([cliente(41), cliente(42, { nome: null }), cliente(43, { nome: '', telefone: '551190000002' })]);
    const [a, b, c] = cartoes(f);
    const link = a.querySelector('h3.otz-card-tarefa__titulo > a')!;
    expect(link.getAttribute('href')).toBe('/atendimento/41');
    expect(link.hasAttribute('aria-label')).toBe(false);
    expect(texto(link)).toBe('Ana Exemplo (11 90000-0001)');
    expect(texto(b.querySelector('h3 a'))).toBe('11 90000-0001');
    expect(texto(c.querySelector('h3 a'))).toBe('11 9000-0002');
    // Só um link com o nome (Spec 39, D6: o outro link do cartão é o botão "Responder"), e o resto do cartão fica fora dele
    for (const x of [a, b, c]) {
      expect(x.querySelectorAll('a:not([data-acao="responder"])').length).toBe(1);
      expect(x.querySelectorAll('a').length).toBe(2);
      expect(x.querySelector('h3 a')!.contains(x.querySelector('[data-espera]'))).toBe(false);
    }
    f.destroy();
  });

  it('telefone que não é número (jid) ou sem o 55: aparece como veio', async () => {
    const f = await abrir([
      cliente(1, { nome: null, telefone: '123456789012345@lid' }),
      cliente(2, { nome: null, telefone: '11900000001' }),
    ]);
    expect(cartoes(f).map((c) => texto(c.querySelector('h3 a')))).toEqual(['123456789012345@lid', '11900000001']);
    f.destroy();
  });

  it('test_ca21_9_numero_motivo_e_ultima: "Número:", "Motivo:" e "Última mensagem" só quando houver', async () => {
    const f = await abrir([cliente(1), cliente(2, { ultima_mensagem: null }), cliente(3, { ultima_mensagem: '' })]);
    const [a, b, c] = cartoes(f);
    const tipo = a.querySelector('.otz-card-tarefa__tipo')!;
    expect(texto(tipo)).toBe('Número: Loja Exemplo');
    expect(tipo.querySelector('[aria-hidden="true"]')).not.toBeNull();
    expect(texto(a.querySelector('.otz-card-tarefa__responsavel'))).toBe('Motivo: Pedido de reembolso');
    expect(texto(a)).toContain('Última mensagem: "Quero falar com alguém"');
    expect(texto(b)).not.toContain('Última mensagem');
    expect(texto(c)).not.toContain('Última mensagem');
    f.destroy();
  });

  it('test_ca21_9_realertas_0_1_3: tag "Aguardando colaborador" sempre; realertas só com > 0', async () => {
    const f = await abrir([
      cliente(1, { alertas_enviados: 0 }),
      cliente(2, { alertas_enviados: 1 }),
      cliente(3, { alertas_enviados: 3 }),
    ]);
    const [a, b, c] = cartoes(f);
    for (const x of [a, b, c]) {
      const tag = Array.from(x.querySelectorAll('.otz-card-tarefa__tags .otz-tag')).find((t) => texto(t) === 'Aguardando colaborador')!;
      expect(tag).toBeDefined();
      expect(tag.classList.contains('otz-tag--externo')).toBe(true);
      expect(tag.querySelector('i.pi.pi-clock[aria-hidden="true"]')).not.toBeNull();
    }
    expect(a.querySelector('[data-realertas]')).toBeNull();
    expect(texto(a)).not.toContain('realerta');
    expect(texto(b.querySelector('[data-realertas]'))).toBe('1 realerta no grupo');
    expect(texto(c.querySelector('[data-realertas]'))).toBe('3 realertas no grupo');
    expect(c.querySelector('[data-realertas]')!.classList.contains('otz-tag')).toBe(true);
    f.destroy();
  });

  it('test_ca21_9_prazo: ícone, "Esperando há 25 min · desde 16/10 14:05" em <time datetime>', async () => {
    const f = await abrir([cliente(7)]);
    const prazo = el(f).querySelector('[data-espera="7"]')!;
    expect(prazo.classList.contains('otz-card-tarefa__prazo')).toBe(true);
    // Spec 41 (D1): sem config o limite do número é 10 min; 25 min passa do dobro (20): erro, não alerta
    expect(prazo.getAttribute('data-urgencia')).toBe('erro');
    expect(prazo.classList.contains('aguardando__prazo--alerta')).toBe(false);
    expect(prazo.classList.contains('otz-card-tarefa__prazo--atrasado')).toBe(true);
    expect(prazo.querySelector('i.pi.pi-exclamation-circle[aria-hidden="true"]')).not.toBeNull();
    expect(texto(prazo)).toBe('Esperando há 25 min · desde 16/10 14:05');
    const t = prazo.querySelector('time')!;
    expect(t.getAttribute('datetime')).toBe('2026-10-16T14:05:00');
    expect(texto(t)).toBe('16/10 14:05');
    expect(texto(prazo)).not.toMatch(/aguardando há/i);
    f.destroy();
  });

  it('CA41.2_limite_do_item: 25 min com limite 15 do próprio item é alerta (entre o limite e o dobro)', async () => {
    const f = await abrir([cliente(7, { alerta_sem_resposta_min: 15 })]);
    const prazo = el(f).querySelector('[data-espera="7"]')!;
    expect(prazo.getAttribute('data-urgencia')).toBe('alerta');
    expect(prazo.classList.contains('aguardando__prazo--alerta')).toBe(true);
    f.destroy();
  });

  it('menos de 1 min e desde no futuro (relógio do servidor adiantado): "Esperando há menos de 1 min"', async () => {
    const f = await abrir([cliente(1, { desde: '2026-10-16T14:29:31' }), cliente(2, { desde: '2026-10-16T15:00:00' })]);
    expect(texto(el(f).querySelector('[data-espera="1"]'))).toContain('Esperando há menos de 1 min');
    expect(texto(el(f).querySelector('[data-espera="2"]'))).toContain('Esperando há menos de 1 min');
    f.destroy();
  });

  it('test_ca21_9_desde_invalido: sem "Esperando há", sem ícone e sem quebrar o cartão', async () => {
    const f = await abrir([cliente(1, { desde: 'ontem à tarde' }), cliente(2, { desde: '' })]);
    for (const id of [1, 2]) {
      const prazo = el(f).querySelector(`[data-espera="${id}"]`)!;
      expect(prazo).not.toBeNull();
      expect(texto(prazo)).not.toContain('Esperando há');
      expect(prazo.querySelector('i')).toBeNull();
    }
    expect(cartoes(f).length).toBe(2);
    f.destroy();
  });

  it('texto hostil (HTML, RTL, emoji) em nome, motivo, apelido e última mensagem vira texto', async () => {
    const f = await abrir([cliente(1, { nome: HOSTIL, motivo: HOSTIL, numero_apelido: HOSTIL, ultima_mensagem: HOSTIL })]);
    const [c] = cartoes(f);
    expect(c.querySelector('img, script, b')).toBeNull();
    expect(texto(c)).toContain('<img src=x onerror=alert(1)>');
    expect(texto(c)).toContain('مرحبا 🌸');
    for (const i of Array.from(c.querySelectorAll('i'))) {
      expect(i.classList.contains('pi')).toBe(true);
      expect(i.getAttribute('aria-hidden')).toBe('true');
    }
    f.destroy();
  });

  it('última mensagem enorme fica inteira (sem corte por reticências no texto)', async () => {
    const longa = 'palavra '.repeat(400).trim();
    const f = await abrir([cliente(1, { ultima_mensagem: longa })]);
    expect(texto(cartoes(f)[0])).toContain(longa);
    expect(texto(cartoes(f)[0])).not.toContain('…');
    f.destroy();
  });
});

// -------------------------------------------------------------------------------------------
describe('CA21.10 aguardando: estados e polling', () => {
  it('test_ca21_10_carregando_so_com_lista_vazia: aria-busy e "Carregando a fila"', async () => {
    const f = TestBed.createComponent(AguardandoPage);
    await bombear(f);
    const e = estado(f)!;
    expect(e.getAttribute('aria-busy')).toBe('true');
    expect(texto(e)).toContain('Carregando a fila');
    expect(e.querySelector('img')?.getAttribute('src')).toContain('wait.svg');
    expect(e.querySelector('img')?.getAttribute('alt')).toBe('');
    expect(comoFuncionaDepoisDe(f, e)).toBe(true);
    pedido().flush([cliente(1)]);
    await bombear(f);
    // Recarregar com a lista na tela (Tentar de novo não existe aqui; carga normal pelo serviço) não troca por "Carregando"
    TestBed.inject(AguardandoService).carregar();
    await bombear(f);
    expect(estado(f)).toBeNull();
    expect(cartoes(f).length).toBe(1);
    pedido().flush([cliente(1)]);
    f.destroy();
  });

  it('test_ca21_10_vazio: "Ninguém na fila" com o texto do fragmento e o Como funciona depois', async () => {
    const f = await abrir([]);
    const e = estado(f)!;
    expect(texto(e)).toContain('Ninguém na fila');
    expect(texto(e)).toContain(
      'Nenhum cliente está aguardando um colaborador agora. Quando a IA ou o sistema transferir uma conversa, ela aparece aqui.',
    );
    expect(e.querySelector('img')?.getAttribute('src')).toContain('empty-state.svg');
    expect(el(f).querySelector('ul[aria-label="Clientes aguardando"]')).toBeNull();
    expect(comoFuncionaDepoisDe(f, e)).toBe(true);
    f.destroy();
  });

  it('resposta que não é lista (objeto, null): fica no vazio, sem quebrar', async () => {
    let f = await abrir({ itens: [cliente(1)] });
    expect(texto(estado(f))).toContain('Ninguém na fila');
    f.destroy();
    f = await abrir(null);
    expect(texto(estado(f))).toContain('Ninguém na fila');
    f.destroy();
  });

  it('test_ca21_10_erro_e_tentar_de_novo: role=alert, mensagem da API e o GET de novo', async () => {
    const f = TestBed.createComponent(AguardandoPage);
    await bombear(f);
    pedido().flush({ detail: 'Fila indisponível agora' }, { status: 503, statusText: 'x' });
    await bombear(f);
    let e = estado(f)!;
    expect(e.getAttribute('role')).toBe('alert');
    expect(texto(e)).toContain('Não conseguimos carregar a fila');
    expect(texto(e)).toContain('Fila indisponível agora');
    expect(e.querySelector('img')?.getAttribute('src')).toContain('generic-system-error.svg');
    expect(comoFuncionaDepoisDe(f, e)).toBe(true);
    Array.from(e.querySelectorAll('button')).find((b) => texto(b) === 'Tentar de novo')!.click();
    await bombear(f);
    pedido().flush({}, { status: 500, statusText: 'x' });
    await bombear(f);
    e = estado(f)!;
    expect(texto(e)).toContain('Não foi possível carregar a fila de clientes aguardando. (HTTP 500)');
    Array.from(e.querySelectorAll('button')).find((b) => texto(b) === 'Tentar de novo')!.click();
    await bombear(f);
    pedido().flush([cliente(1)]);
    await bombear(f);
    expect(cartoes(f).length).toBe(1);
    expect(el(f).querySelector('[role="alert"]')).toBeNull();
    f.destroy();
  });

  it('test_ca21_10_como_funciona_depois_da_fila: com a lista, o Como funciona vem depois da seção', async () => {
    const f = await abrir();
    const secao = el(f).querySelector('section[aria-labelledby]')!;
    expect(comoFuncionaDepoisDe(f, secao)).toBe(true);
    expect(el(f).querySelector('app-como-funciona')!.getAttribute('chave') ?? 'aguardando.comoFunciona').toBe(
      'aguardando.comoFunciona',
    );
    f.destroy();
  });

  it('test_ca21_10_polling_silencioso_recalcula: 10 s depois, sem "Carregando", a espera sobe', async () => {
    const f = await abrir([cliente(1)]);
    expect(texto(el(f).querySelector('[data-espera="1"]'))).toContain('Esperando há 25 min');
    vi.setSystemTime(new Date(AGORA.getTime() + 2 * 60_000));
    vi.advanceTimersByTime(INTERVALO_ATENDIMENTO_MS);
    await bombear(f);
    // Durante a consulta, nada de "Carregando"
    expect(estado(f)).toBeNull();
    pedido().flush([cliente(1)]);
    await bombear(f);
    expect(texto(el(f).querySelector('[data-espera="1"]'))).toContain('Esperando há 27 min');
    f.destroy();
  });

  it('polling com erro no meio: a lista fica, sem alerta; a próxima volta normal', async () => {
    const f = await abrir([cliente(1), cliente(2)]);
    vi.advanceTimersByTime(INTERVALO_ATENDIMENTO_MS);
    await bombear(f);
    pedido().flush({ detail: 'caiu' }, { status: 502, statusText: 'x' });
    await bombear(f);
    expect(cartoes(f).length).toBe(2);
    expect(el(f).querySelector('[role="alert"]')).toBeNull();
    vi.advanceTimersByTime(INTERVALO_ATENDIMENTO_MS);
    await bombear(f);
    pedido().flush([cliente(2)]);
    await bombear(f);
    expect(cartoes(f).length).toBe(1);
    expect(texto(el(f).querySelector('.otz-secao__contadores .otz-tag'))).toBe('1 cliente');
    f.destroy();
  });

  it('ao sair da tela o polling para (nenhum GET depois)', async () => {
    const f = await abrir();
    f.destroy();
    vi.advanceTimersByTime(INTERVALO_ATENDIMENTO_MS * 5);
    http.expectNone(URL);
  });
});

// -------------------------------------------------------------------------------------------
describe('CA21.18 a CA21.20 aguardando: vocabulário, ícones e só-ícone', () => {
  it('test_ca21_18_aguardando_vocabulario: em todos os estados', async () => {
    let f = await abrir([cliente(1, { alertas_enviados: 2 }), cliente(2, { nome: null })]);
    expect(vocabulario(el(f))).toEqual([]);
    f.destroy();
    f = await abrir([]);
    expect(vocabulario(el(f))).toEqual([]);
    f.destroy();
    f = TestBed.createComponent(AguardandoPage);
    await bombear(f);
    expect(vocabulario(el(f))).toEqual([]);
    pedido().flush({}, { status: 500, statusText: 'x' });
    await bombear(f);
    expect(vocabulario(el(f))).toEqual([]);
    f.destroy();
  });

  it('textos de ajuda da fila sem o vocabulário proibido (e "o sistema" no lugar de "o bot")', () => {
    for (const chave of ['aguardando.comoFunciona', 'aguardando.tempo', 'aguardando.realerta'] as const) {
      const e = TEXTOS[chave] as unknown as { texto?: unknown; frases?: unknown[]; titulo?: string; rotulo?: string };
      const partes = [e.titulo ?? '', e.rotulo ?? ''];
      if (e.texto) partes.push(textoDe(e.texto as never));
      for (const fr of e.frases ?? []) partes.push(textoDe(fr as never));
      for (const p of partes) for (const r of PROIBIDAS) expect(r.test(p), `${chave}: ${p}`).toBe(false);
    }
  });

  it('test_ca21_19_aguardando: toda tag tem texto e todo ícone é i.pi[aria-hidden]', async () => {
    const f = await abrir([cliente(1, { alertas_enviados: 3 })]);
    for (const i of Array.from(el(f).querySelectorAll('i')).filter((x) => !x.closest('app-ajuda, app-como-funciona'))) {
      expect(i.classList.contains('pi'), i.outerHTML).toBe(true);
      expect(i.getAttribute('aria-hidden'), i.outerHTML).toBe('true');
    }
    for (const t of Array.from(el(f).querySelectorAll('.otz-tag'))) expect(texto(t)).not.toBe('');
    f.destroy();
  });

  it('test_ca21_20_aguardando: botões e links com texto ou aria-label; nada escondido até o hover', async () => {
    const f = await abrir([cliente(1)]);
    for (const b of foraDaAjuda(el(f)).filter((e) => e.tagName === 'A' || e.tagName === 'BUTTON')) {
      if (!texto(b)) expect((b.getAttribute('aria-label') ?? '').trim()).not.toBe('');
    }
    for (const e of foraDaAjuda(el(f))) {
      const c = e.getAttribute('class') ?? '';
      expect(/opacity-0|invisible|group-hover|\bhidden\b|truncate/.test(c), `${e.tagName}.${c}`).toBe(false);
      expect(e.hasAttribute('hidden')).toBe(false);
    }
    // Spec 39 (D6): o "Voltar às conversas" saiu do Aguardando
    expect(Array.from(el(f).querySelectorAll('a')).some((a) => texto(a) === 'Voltar às conversas')).toBe(false);
    f.destroy();
  });
});
