// QA da spec 31 (painel): lista com "Carregar mais". CA31.1 (limite=50, contador, botão, antes_de com os
// mesmos filtros, sem duplicar, página curta esconde), CA31.2 (trocar filtro volta à primeira página e
// descarta resposta atrasada), CA31.3 (polling une sem duplicar), CA31.10 (lista sem jid cru) e o erro
// do "Carregar mais" com "Tentar de novo". Ataques: lista vazia, clique duplo, corrida entre polling e
// "Carregar mais", unicode no nome, jid malformado. API simulada; dados sintéticos.
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { provideSpartanHlm } from '@spartan-ng/helm/utils';
import { ConversaAtendimento, Numero, Status } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { StatusService } from '../core/status.service';
import { AtendimentoListaPage } from './atendimento-lista.page';
import { AtendimentoService, INTERVALO_ATENDIMENTO_MS, PAGINA_ATENDIMENTO } from './atendimento.service';

@Component({ template: '' })
class Filha {}

class StatusFalso {
  readonly status = signal<Status | null>({
    evolution: { estado: 'open' },
    conversas: { total: 0, autorizadas: 0, pendentes: 0 },
    ultima_mensagem_em: null,
    perfil: 'ATENDIMENTO',
  } as Status);
  readonly erro = signal(false);
  atualizar(): void {}
}

const URL_LISTA = '/api/atendimento/conversas';

function conversa(id: number, extra: Partial<ConversaAtendimento> = {}): ConversaAtendimento {
  return {
    conversa_id: id,
    numero_id: 2,
    numero_apelido: 'Loja Centro',
    jid: `55429999${String(id % 10000).padStart(4, '0')}@s.whatsapp.net`,
    nome: `Maria Exemplo ${id}`,
    estado: 'ia',
    ultimo_cliente_em: '2026-10-16T09:00:00',
    ultimo_humano_em: null,
    ultima_mensagem_em: '2026-10-16T09:05:00',
    bloqueado: false,
    ultima_mensagem: `Oi ${id}`,
    ...extra,
  };
}

// ids decrescentes, como o servidor devolve (mais recente primeiro)
function pagina(de: number, n: number): ConversaAtendimento[] {
  return Array.from({ length: n }, (_, i) => conversa(de - i));
}

function numero(id: number, apelido: string): Numero {
  return {
    id, instancia: `atend-${id}`, apelido, telefone: null, status: 'conectado', status_em: null,
    principal: false, ativo: true, destino_padrao: null, conversas: 0,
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
function pedidosLista(): TestRequest[] {
  return http.match((r) => r.method === 'GET' && r.url === URL_LISTA);
}
function pedidoLista(): TestRequest {
  return http.expectOne((r) => r.method === 'GET' && r.url === URL_LISTA);
}
function responderNumeros(): void {
  http.match((r) => r.url === '/api/numeros').forEach((r) => r.flush([numero(2, 'Loja Centro'), numero(3, 'Suporte')]));
}
async function abrir(lista: ConversaAtendimento[]): Promise<ComponentFixture<AtendimentoListaPage>> {
  const f = TestBed.createComponent(AtendimentoListaPage);
  f.detectChanges();
  responderNumeros();
  pedidoLista().flush(lista);
  await bombear(f);
  return f;
}
function linhas(f: ComponentFixture<unknown>): HTMLTableRowElement[] {
  return Array.from(el(f).querySelectorAll<HTMLTableRowElement>('table[aria-label="Conversas do atendimento"] tbody tr'));
}
function idsNaTela(f: ComponentFixture<unknown>): number[] {
  return linhas(f).map((l) => Number(l.querySelector('a')!.getAttribute('href')!.split('/').pop()));
}
function contagem(f: ComponentFixture<unknown>): string {
  return texto(el(f).querySelector('[data-contagem]'));
}
function botaoMais(f: ComponentFixture<unknown>): HTMLButtonElement | undefined {
  return Array.from(el(f).querySelectorAll<HTMLButtonElement>('button')).find((b) =>
    ['Carregar mais', 'Carregando…', 'Tentar de novo'].includes(texto(b)) && b.closest('.otz-secao__acoes'),
  );
}
function escolherNumero(f: ComponentFixture<unknown>, valor: string): void {
  const s = el(f).querySelector<HTMLSelectElement>('#atendimento-numero')!;
  s.value = valor;
  s.dispatchEvent(new Event('change'));
}
function botaoEstado(f: ComponentFixture<unknown>, rotulo: string): HTMLButtonElement {
  const g = el(f).querySelector<HTMLElement>('[role="group"][aria-labelledby]')!;
  return Array.from(g.querySelectorAll<HTMLButtonElement>('button')).find((x) => texto(x) === rotulo)!;
}
function enviarBusca(f: ComponentFixture<unknown>, valor: string): void {
  const campo = el(f).querySelector<HTMLInputElement>('#atendimento-busca')!;
  campo.value = valor;
  campo.dispatchEvent(new Event('input'));
  el(f).querySelector<HTMLFormElement>('form[role="search"]')!.dispatchEvent(new Event('submit', { cancelable: true }));
}

beforeEach(() => {
  vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: '**', component: Filha }]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      provideSpartanHlm(),
      { provide: StatusService, useValue: new StatusFalso() },
    ],
  });
  http = TestBed.inject(HttpTestingController);
});

afterEach(() => {
  vi.useRealTimers();
  vi.restoreAllMocks();
  localStorage.clear();
});

describe('CA31.1 lista: Carregar mais', () => {
  it('CA31.1_primeira_carga_manda_limite_50', async () => {
    const f = TestBed.createComponent(AtendimentoListaPage);
    f.detectChanges();
    responderNumeros();
    const r = pedidoLista();
    expect(PAGINA_ATENDIMENTO).toBe(50);
    expect(r.request.params.get('limite')).toBe('50');
    expect(r.request.params.has('antes_de')).toBe(false);
    r.flush([]);
    f.destroy();
  });

  it('CA31.1_50_conversas_mostra_contador_carregadas_e_botao', async () => {
    const f = await abrir(pagina(200, 50));
    expect(contagem(f)).toBe('50 conversas carregadas');
    expect(botaoMais(f)).toBeDefined();
    expect(texto(botaoMais(f))).toBe('Carregar mais');
    f.destroy();
  });

  it('CA31.1_clique_pede_antes_de_da_ultima_com_os_mesmos_filtros_e_acrescenta', async () => {
    const f = await abrir(pagina(200, 50));
    escolherNumero(f, '3');
    pedidoLista().flush(pagina(200, 50));
    await bombear(f);
    botaoEstado(f, 'Colaborador').click();
    pedidoLista().flush(pagina(200, 50));
    await bombear(f);
    enviarBusca(f, 'maria 🌸');
    pedidoLista().flush(pagina(200, 50));
    await bombear(f);

    botaoMais(f)!.click();
    await bombear(f);
    const r = pedidoLista();
    expect(r.request.params.get('antes_de')).toBe('151');
    expect(r.request.params.get('limite')).toBe('50');
    expect(r.request.params.get('numero_id')).toBe('3');
    expect(r.request.params.get('estado')).toBe('humano');
    expect(r.request.params.get('busca')).toBe('maria 🌸');
    expect(texto(botaoMais(f))).toBe('Carregando…');
    expect(botaoMais(f)!.disabled).toBe(true);
    expect(botaoMais(f)!.getAttribute('aria-busy')).toBe('true');
    // 151 já estava na tela (repetida) + 19 novas (150..132): sem duplicar
    r.flush([...pagina(151, 3), ...pagina(148, 17)]);
    await bombear(f);
    expect(linhas(f)).toHaveLength(69);
    expect(new Set(idsNaTela(f)).size).toBe(69);
    f.destroy();
  });

  it('CA31.1_pagina_curta_esconde_o_botao_e_o_contador_volta', async () => {
    const f = await abrir(pagina(200, 50));
    botaoMais(f)!.click();
    pedidoLista().flush(pagina(150, 7));
    await bombear(f);
    expect(botaoMais(f)).toBeUndefined();
    expect(contagem(f)).toBe('57 conversas');
    f.destroy();
  });

  it('CA31.1_pagina_cheia_de_novo_mantem_o_botao', async () => {
    const f = await abrir(pagina(200, 50));
    botaoMais(f)!.click();
    pedidoLista().flush(pagina(150, 50));
    await bombear(f);
    expect(botaoMais(f)).toBeDefined();
    expect(contagem(f)).toBe('100 conversas carregadas');
    f.destroy();
  });

  it('CA31.1_49_conversas_nao_mostra_botao_nem_carregadas', async () => {
    const f = await abrir(pagina(200, 49));
    expect(botaoMais(f)).toBeUndefined();
    expect(contagem(f)).toBe('49 conversas');
    f.destroy();
  });

  it('CA31.1_lista_vazia_sem_botao_e_sem_chamada_extra', async () => {
    const f = TestBed.createComponent(AtendimentoListaPage);
    f.detectChanges();
    responderNumeros();
    pedidoLista().flush([]);
    await bombear(f);
    expect(botaoMais(f)).toBeUndefined();
    TestBed.inject(AtendimentoService).carregarMais();
    http.expectNone((r) => r.url === URL_LISTA);
    f.destroy();
  });

  it('CA31.1_clique_duplo_so_gera_uma_requisicao', async () => {
    const f = await abrir(pagina(200, 50));
    const b = botaoMais(f)!;
    b.click();
    b.click();
    TestBed.inject(AtendimentoService).carregarMais();
    await bombear(f);
    const reqs = pedidosLista();
    expect(reqs).toHaveLength(1);
    reqs[0].flush(pagina(150, 50));
    await bombear(f);
    expect(linhas(f)).toHaveLength(100);
    f.destroy();
  });

  it('CA31.1_erro_no_carregar_mais_mostra_tentar_de_novo_sem_perder_a_lista', async () => {
    const f = await abrir(pagina(200, 50));
    botaoMais(f)!.click();
    pedidoLista().flush({ detail: 'falhou' }, { status: 500, statusText: 'x' });
    await bombear(f);
    expect(linhas(f)).toHaveLength(50);
    expect(el(f).querySelector('.otz-secao__acoes [role="alert"]')).not.toBeNull();
    expect(texto(botaoMais(f))).toBe('Tentar de novo');
    expect(botaoMais(f)!.disabled).toBe(false);
    // tentar de novo pede a mesma página e, ao dar certo, o erro some
    botaoMais(f)!.click();
    await bombear(f);
    const r = pedidoLista();
    expect(r.request.params.get('antes_de')).toBe('151');
    r.flush(pagina(150, 10));
    await bombear(f);
    expect(linhas(f)).toHaveLength(60);
    expect(el(f).querySelector('.otz-secao__acoes [role="alert"]')).toBeNull();
    f.destroy();
  });

  it('CA31.1_erro_de_rede_status_0_tambem_aparece', async () => {
    const f = await abrir(pagina(200, 50));
    botaoMais(f)!.click();
    pedidoLista().error(new ProgressEvent('error'));
    await bombear(f);
    expect(texto(botaoMais(f))).toBe('Tentar de novo');
    expect(linhas(f)).toHaveLength(50);
    f.destroy();
  });

  it('CA31.1_pagina_vazia_do_carregar_mais_encerra', async () => {
    const f = await abrir(pagina(200, 50));
    botaoMais(f)!.click();
    pedidoLista().flush([]);
    await bombear(f);
    expect(botaoMais(f)).toBeUndefined();
    expect(contagem(f)).toBe('50 conversas');
    f.destroy();
  });
});

describe('CA31.2 lista: filtro volta à primeira página', () => {
  it('CA31.2_trocar_numero_pede_sem_antes_de_e_descarta_o_carregar_mais_atrasado', async () => {
    const f = await abrir(pagina(200, 50));
    botaoMais(f)!.click();
    const atrasado = pedidoLista();
    expect(atrasado.request.params.get('antes_de')).toBe('151');
    escolherNumero(f, '3');
    await bombear(f);
    const nova = pedidoLista();
    expect(nova.request.params.has('antes_de')).toBe(false);
    expect(nova.request.params.get('numero_id')).toBe('3');
    // a resposta atrasada do filtro antigo chega antes da nova: não pode entrar
    atrasado.flush(pagina(150, 50));
    await bombear(f);
    nova.flush(pagina(900, 3));
    await bombear(f);
    expect(idsNaTela(f)).toEqual([900, 899, 898]);
    expect(botaoMais(f)).toBeUndefined();
    expect(contagem(f)).toBe('3 conversas');
    f.destroy();
  });

  it('CA31.2_resposta_atrasada_depois_da_nova_tambem_e_descartada', async () => {
    const f = await abrir(pagina(200, 50));
    botaoMais(f)!.click();
    const atrasado = pedidoLista();
    botaoEstado(f, 'Colaborador').click();
    await bombear(f);
    const nova = pedidoLista();
    nova.flush(pagina(900, 50));
    await bombear(f);
    atrasado.flush(pagina(150, 50));
    await bombear(f);
    expect(linhas(f)).toHaveLength(50);
    expect(idsNaTela(f)[0]).toBe(900);
    f.destroy();
  });

  it('CA31.2_erro_atrasado_do_carregar_mais_antigo_nao_aparece_no_filtro_novo', async () => {
    const f = await abrir(pagina(200, 50));
    botaoMais(f)!.click();
    const atrasado = pedidoLista();
    enviarBusca(f, 'zé');
    await bombear(f);
    const nova = pedidoLista();
    nova.flush(pagina(900, 50));
    await bombear(f);
    atrasado.flush({ detail: 'x' }, { status: 500, statusText: 'x' });
    await bombear(f);
    expect(el(f).querySelector('.otz-secao__acoes [role="alert"]')).toBeNull();
    expect(texto(botaoMais(f))).toBe('Carregar mais');
    f.destroy();
  });

  it('CA31.2_busca_e_estado_tambem_voltam_a_primeira_pagina', async () => {
    const f = await abrir(pagina(200, 50));
    botaoMais(f)!.click();
    pedidoLista().flush(pagina(150, 50));
    await bombear(f);
    enviarBusca(f, 'a');
    await bombear(f);
    const r = pedidoLista();
    expect(r.request.params.has('antes_de')).toBe(false);
    expect(r.request.params.get('busca')).toBe('a');
    r.flush(pagina(10, 2));
    await bombear(f);
    expect(idsNaTela(f)).toEqual([10, 9]);
    f.destroy();
  });
});

describe('CA31.3 lista: polling com páginas extras', () => {
  it('CA31.3_polling_atualiza_a_primeira_pagina_mantem_as_outras_e_nao_duplica', async () => {
    const f = await abrir(pagina(200, 50));
    botaoMais(f)!.click();
    pedidoLista().flush(pagina(150, 50));
    await bombear(f);
    expect(linhas(f)).toHaveLength(100);

    vi.advanceTimersByTime(INTERVALO_ATENDIMENTO_MS);
    const poll = pedidoLista();
    expect(poll.request.params.has('antes_de')).toBe(false);
    // a conversa 120 (da segunda página) subiu para o topo; a 200 virou "Maria Nova" e há uma 201
    const primeira = [
      conversa(120, { nome: 'Subiu 🚀' }),
      conversa(201),
      conversa(200, { nome: 'Maria Nova' }),
      ...pagina(199, 47),
    ];
    poll.flush(primeira);
    await bombear(f);
    const ids = idsNaTela(f);
    expect(new Set(ids).size).toBe(ids.length);
    expect(ids.slice(0, 3)).toEqual([120, 201, 200]);
    expect(ids.filter((i) => i === 120)).toHaveLength(1);
    // as da segunda página que não vieram na primeira continuam (149..101 sem a 120)
    expect(ids).toContain(150);
    expect(ids).toContain(101);
    // 50 da primeira página + as 51 antigas que não vieram nela (100 menos 49 que subiram/repetiram)
    expect(ids).toHaveLength(101);
    expect(texto(linhas(f)[0])).toContain('Subiu 🚀');
    expect(texto(linhas(f)[2])).toContain('Maria Nova');
    f.destroy();
  });

  it('CA31.3_polling_nao_muda_temMais_nem_o_botao', async () => {
    const f = await abrir(pagina(200, 50));
    botaoMais(f)!.click();
    pedidoLista().flush(pagina(150, 50));
    await bombear(f);
    vi.advanceTimersByTime(INTERVALO_ATENDIMENTO_MS);
    // a primeira página veio curta (poucas conversas): temMais continua true
    pedidoLista().flush(pagina(200, 5));
    await bombear(f);
    expect(botaoMais(f)).toBeDefined();
    expect(contagem(f)).toBe('100 conversas carregadas');
    f.destroy();
  });

  it('CA31.3_polling_com_erro_nao_derruba_as_extras', async () => {
    const f = await abrir(pagina(200, 50));
    botaoMais(f)!.click();
    pedidoLista().flush(pagina(150, 50));
    await bombear(f);
    vi.advanceTimersByTime(INTERVALO_ATENDIMENTO_MS);
    pedidoLista().flush({ detail: 'x' }, { status: 500, statusText: 'x' });
    await bombear(f);
    expect(linhas(f)).toHaveLength(100);
    f.destroy();
  });

  it('CA31.3_corrida_polling_chega_antes_do_carregar_mais_sem_duplicar_nem_perder', async () => {
    const f = await abrir(pagina(200, 50));
    botaoMais(f)!.click();
    const mais = pedidoLista();
    vi.advanceTimersByTime(INTERVALO_ATENDIMENTO_MS);
    const poll = pedidosLista();
    expect(poll).toHaveLength(1);
    // o polling (sem extras ainda) chega primeiro com uma conversa nova no topo
    poll[0].flush([conversa(201), ...pagina(200, 49)]);
    await bombear(f);
    // a página extra chega depois, pedida a partir da 151
    mais.flush(pagina(150, 50));
    await bombear(f);
    const ids = idsNaTela(f);
    expect(new Set(ids).size).toBe(ids.length);
    expect(ids).toContain(201);
    expect(ids).toContain(101);
    expect(ids).toHaveLength(100);
    f.destroy();
  });

  it('CA31.3_corrida_carregar_mais_chega_antes_do_polling_em_voo', async () => {
    const f = await abrir(pagina(200, 50));
    vi.advanceTimersByTime(INTERVALO_ATENDIMENTO_MS);
    const poll = pedidoLista();
    botaoMais(f)!.click();
    await bombear(f);
    const mais = pedidoLista();
    mais.flush(pagina(150, 50));
    await bombear(f);
    // o polling é mais antigo que o "Carregar mais": a resposta dele é da carga anterior e é ignorada
    // OU une sem perder; em qualquer caso a tela não pode perder as 100 conversas nem duplicar
    poll.flush(pagina(200, 50));
    await bombear(f);
    const ids = idsNaTela(f);
    expect(new Set(ids).size).toBe(ids.length);
    expect(ids).toHaveLength(100);
    f.destroy();
  });
});

describe('CA31.10 lista: telefone legível', () => {
  it('CA31.10_jid_aparece_so_no_title_e_o_texto_e_o_telefone', async () => {
    const f = await abrir([
      conversa(1, { jid: '5542999998888@s.whatsapp.net' }),
      conversa(2, { jid: '123456@lid', nome: 'Ana 🌸 مرحبا' }),
      conversa(3, { jid: 'status@broadcast', nome: null as unknown as string }),
      conversa(4, { jid: '' }),
    ]);
    const spans = Array.from(el(f).querySelectorAll<HTMLElement>('.atendimento-lista__jid'));
    expect(spans.map(texto)).toEqual(['42 99999-8888', 'Contato sem telefone', 'status@broadcast', '']);
    expect(spans[0].getAttribute('title')).toBe('5542999998888@s.whatsapp.net');
    expect(el(f).querySelector('code')).toBeNull();
    expect(texto(linhas(f)[0])).not.toContain('@s.whatsapp.net');
    expect(texto(linhas(f)[1])).toContain('Ana 🌸 مرحبا');
    f.destroy();
  });
});
