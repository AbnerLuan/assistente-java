// Spec 07 (painel): grupo interno e avisos à equipe na configuração do número (buscar os grupos da
// instância, escolher, tirar; turnos e alerta com os limites do servidor), a fila "Aguardando
// atendente" com contador no menu (só no ATENDIMENTO), as transferências por motivo no detalhe da
// conversa e no resumo do modo sombra. API sempre simulada (HttpTestingController).
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { provideSpartanHlm } from '@spartan-ng/helm/utils';
import { routes } from '../app.routes';
import {
  ClienteAguardando,
  ConfigAtendimento,
  DetalheAtendimento,
  EventoAtendimento,
  Numero,
  ResumoSugestoes,
  Status,
} from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { AuthService } from '../core/auth.service';
import { Shell } from '../layout/shell';
import { Avisos } from '../shared/avisos';
import { Confirmacao } from '../shared/confirmacao';
import { AguardandoPage, minutosDeEspera } from './aguardando.page';
import { telefoneLegivel } from '../shared/telefone';
import { AguardandoService } from './aguardando.service';
import { AtendimentoConversaPage, transferenciasPorMotivo } from './atendimento-conversa.page';
import { ConfigNumeroPage, enviarFormDoTeste } from '../test/harness-config-numero';
import { SombraPage } from './sombra.page';
import { FILTRO_SOMBRA_VAZIO, SombraService } from './sombra.service';

@Component({ template: '' })
class Vazio {}

const BASE = '/api/atendimento';
const GRUPO = '120363000000000001@g.us';
const OUTRO = '120363000000000002@g.us';

function config(extra: Partial<ConfigAtendimento> = {}): ConfigAtendimento {
  return {
    numero_id: 2,
    modo: 'ia_primeiro',
    agente_id: null,
    limite_diario_usd: 1,
    agrupamento_s: 8,
    carencia_s: 120,
    retorno_ia_min: 30,
    horario_json: '{}',
    fuso: 'America/Sao_Paulo',
    max_respostas_hora: 30,
    max_turnos_ia: 12,
    grupo_interno_jid: null,
    alerta_sem_resposta_min: 10,
    mensagem_transferencia: 'Vou chamar um atendente para te ajudar, só um momento.',
    atualizado_em: '2026-10-16T09:00:00',
    endpoint_configurado: true,
    ...extra,
  };
}

function numero(id: number, apelido: string): Numero {
  return {
    id,
    instancia: `atend-${id}`,
    apelido,
    telefone: null,
    status: 'conectado',
    status_em: null,
    principal: false,
    ativo: true,
    destino_padrao: null,
    conversas: 0,
  };
}

function aguardando(id: number, extra: Partial<ClienteAguardando> = {}): ClienteAguardando {
  return {
    conversa_id: id,
    numero_id: 2,
    numero_apelido: 'João - Vendas',
    nome: 'Maria',
    telefone: '5542999998888',
    motivo: 'cliente quer cancelar o pedido',
    desde: '2026-10-16T09:00:00',
    alertas_enviados: 0,
    ultima_mensagem: 'comprei semana passada e veio com defeito',
    ...extra,
  };
}

function evento(id: number, extra: Partial<EventoAtendimento> = {}): EventoAtendimento {
  return {
    id,
    tipo: 'estado_alterado',
    de: 'ia',
    para: 'humano',
    origem: 'sistema',
    dados: { motivo: 'erro_ia' },
    criado_em: '2026-10-16T09:00:00',
    ...extra,
  };
}

function detalhe(extra: Partial<DetalheAtendimento> = {}): DetalheAtendimento {
  return {
    conversa_id: 10,
    numero_id: 2,
    numero_apelido: 'João - Vendas',
    jid: '5542999990010@s.whatsapp.net',
    nome: 'Maria',
    estado: 'humano',
    ultimo_cliente_em: '2026-10-16T09:00:00',
    ultimo_humano_em: null,
    ultima_mensagem_em: '2026-10-16T09:03:00',
    bloqueado: false,
    ultima_mensagem: 'oi',
    mensagens: [],
    eventos: [],
    pedidos: [],
    aguardando_humano_desde: '2026-10-16T09:00:00',
    motivo_transferencia: null,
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

function avisos(): string[] {
  return TestBed.inject(Avisos)
    .lista()
    .map((a) => `${a.tipo}|${a.mensagem}`);
}

function botao(f: ComponentFixture<unknown>, rotulo: string): HTMLButtonElement {
  const b = Array.from(el(f).querySelectorAll<HTMLButtonElement>('button')).find((x) => texto(x) === rotulo);
  if (!b) throw new Error(`botão "${rotulo}" não encontrado`);
  return b;
}

beforeEach(() => {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: '**', component: Vazio }]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      provideSpartanHlm(),
      { provide: Confirmacao, useValue: { perguntar: vi.fn() } },
    ],
  });
  http = TestBed.inject(HttpTestingController);
});

afterEach(() => {
  TestBed.inject(AguardandoService).acompanhar(false);
  vi.restoreAllMocks();
  localStorage.clear();
});

// -------------------------------------------------------------------------------------------
// Configuração do número: grupo interno, turnos e alerta
// -------------------------------------------------------------------------------------------

async function abrirConfig(c: ConfigAtendimento = config()): Promise<ComponentFixture<ConfigNumeroPage>> {
  const f = TestBed.createComponent(ConfigNumeroPage);
  f.componentRef.setInput('numeroId', c.numero_id);
  await bombear(f);
  http.match((r) => r.url === '/api/numeros').forEach((r) => r.flush([numero(2, 'Loja')]));
  http.expectOne((r) => r.method === 'GET' && r.url === `${BASE}/numeros/${c.numero_id}/config`).flush(c);
  http.expectOne((r) => r.method === 'GET' && r.url === `${BASE}/numeros/${c.numero_id}/bloqueios`).flush([]);
  await bombear(f);
  // Spec 37 (D7): com o número conectado os grupos são buscados sozinhos ao abrir; aqui vêm vazios
  // (os testes que querem uma lista própria clicam em "Buscar os grupos" de novo)
  http.match((r) => r.method === 'GET' && r.url.endsWith('/grupos')).forEach((r) => r.flush([]));
  await bombear(f);
  return f;
}

function digitar(f: ComponentFixture<unknown>, seletor: string, valor: string): void {
  const i = el(f).querySelector<HTMLInputElement>(seletor);
  if (!i) throw new Error(`campo ${seletor} não encontrado`);
  i.value = valor;
  i.dispatchEvent(new Event('input'));
}

function escolherGrupo(f: ComponentFixture<unknown>, valor: string): void {
  const s = el(f).querySelector<HTMLSelectElement>('#config-grupo_interno_jid')!;
  s.value = valor;
  s.dispatchEvent(new Event('change'));
}

function opcoesDeGrupo(f: ComponentFixture<unknown>): string[] {
  return Array.from(el(f).querySelectorAll<HTMLOptionElement>('#config-grupo_interno_jid option')).map(
    (o) => `${o.value}|${texto(o)}`,
  );
}

async function buscarGrupos(f: ComponentFixture<unknown>): Promise<TestRequest> {
  el(f).querySelector<HTMLButtonElement>('#config-buscar-grupos')!.click();
  await bombear(f);
  return http.expectOne((r) => r.method === 'GET' && r.url === `${BASE}/numeros/2/grupos`);
}

async function salvar(f: ComponentFixture<unknown>): Promise<TestRequest> {
  enviarFormDoTeste(el(f));
  await bombear(f);
  return http.expectOne((r) => r.method === 'PUT' && r.url === `${BASE}/numeros/2/config`);
}

describe('Spec 07 config: grupo interno', () => {
  it('sem grupo, só "Nenhum (só o painel)" (os grupos já vieram sozinhos ao abrir: Spec 37, D7)', async () => {
    const f = await abrirConfig();
    expect(http.match((r) => r.url.endsWith('/grupos'))).toEqual([]);
    expect(opcoesDeGrupo(f)).toEqual(['|Nenhum (só o painel)']);
    expect(el(f).querySelector<HTMLSelectElement>('#config-grupo_interno_jid')!.value).toBe('');
    expect(texto(el(f))).toContain('Avisos à equipe');
    expect(texto(el(f))).not.toContain('Disponível em breve');
    f.destroy();
  });

  it('busca os grupos, escolhe um e o PUT leva só o grupo', async () => {
    const f = await abrirConfig();
    (await buscarGrupos(f)).flush([
      { jid: GRUPO, nome: 'Equipe Vendas' },
      { jid: OUTRO, nome: 'Família 🎉' },
    ]);
    await bombear(f);
    expect(opcoesDeGrupo(f)).toEqual(['|Nenhum (só o painel)', `${GRUPO}|Equipe Vendas`, `${OUTRO}|Família 🎉`]);
    expect(texto(el(f).querySelector('#config-grupo-ajuda'))).toContain('2 grupos encontrados');
    escolherGrupo(f, GRUPO);
    await bombear(f);
    const put = await salvar(f);
    expect(put.request.body).toEqual({ grupo_interno_jid: GRUPO }); // Spec 38: a aba Equipe manda só os campos dela
    put.flush(config({ grupo_interno_jid: GRUPO }));
    await bombear(f);
    expect(avisos()).toContain('sucesso|Configuração salva.');
    f.destroy();
  });

  it('grupo atual aparece antes de buscar; "Nenhum" manda null', async () => {
    const f = await abrirConfig(config({ grupo_interno_jid: GRUPO }));
    expect(opcoesDeGrupo(f)).toEqual(['|Nenhum (só o painel)', `${GRUPO}|Grupo salvo`]); // Spec 37 (D7)
    expect(el(f).querySelector<HTMLSelectElement>('#config-grupo_interno_jid')!.value).toBe(GRUPO);
    // Salvar sem mexer no grupo não manda o grupo (o servidor não consulta a Evolution)
    let put = await salvar(f);
    expect(put.request.body).toEqual({ modo: 'ia_primeiro' });
    put.flush(config({ grupo_interno_jid: GRUPO }));
    await bombear(f);
    escolherGrupo(f, '');
    await bombear(f);
    put = await salvar(f);
    expect(put.request.body).toEqual({ grupo_interno_jid: null });
    put.flush(config());
    f.destroy();
  });

  it('grupo atual que a instância não lista mais continua visível, marcado', async () => {
    const f = await abrirConfig(config({ grupo_interno_jid: GRUPO }));
    (await buscarGrupos(f)).flush([{ jid: OUTRO, nome: 'Outro' }]);
    await bombear(f);
    expect(opcoesDeGrupo(f)).toEqual(['|Nenhum (só o painel)', `${GRUPO}|Grupo salvo`, `${OUTRO}|Outro`]); // Spec 37 (D7)
    f.destroy();
  });

  it('Evolution indisponível ao buscar: mensagem e o resto da tela continua', async () => {
    const f = await abrirConfig();
    (await buscarGrupos(f)).flush({ ok: false, erro: 'evolution_indisponivel' }, { status: 502, statusText: 'x' });
    await bombear(f);
    expect(el(f).querySelector('#config-grupo-erro')).not.toBeNull();
    expect(texto(el(f).querySelector('#config-grupo-erro'))).toContain('grupos');
    expect(botao(f, 'Buscar de novo').disabled).toBe(false); // Spec 37 (D7): a primeira busca já foi feita sozinha
    expect(botao(f, 'Salvar').disabled).toBe(false);
    f.destroy();
  });

  it('sem grupos: diz que o número não participa de nenhum', async () => {
    const f = await abrirConfig();
    (await buscarGrupos(f)).flush([]);
    await bombear(f);
    expect(texto(el(f).querySelector('#config-grupo-ajuda'))).toContain('não participa de nenhum grupo');
    f.destroy();
  });

  it('422 do servidor (grupo fora da lista) vira aviso com o detail', async () => {
    const f = await abrirConfig();
    (await buscarGrupos(f)).flush([{ jid: GRUPO, nome: 'Equipe' }]);
    await bombear(f);
    escolherGrupo(f, GRUPO);
    await bombear(f);
    (await salvar(f)).flush(
      { detail: 'grupo interno não está entre os grupos do WhatsApp deste número' },
      { status: 422, statusText: 'x' },
    );
    await bombear(f);
    expect(avisos()).toContain('erro|grupo interno não está entre os grupos do WhatsApp deste número');
    f.destroy();
  });
});

describe('Spec 07 config: turnos e alerta', () => {
  it('valores atuais e mudanças no PUT', async () => {
    const f = await abrirConfig(config({ max_turnos_ia: 5, alerta_sem_resposta_min: 15 }));
    expect(el(f).querySelector<HTMLInputElement>('#config-max_turnos_ia')!.value).toBe('5');
    expect(el(f).querySelector<HTMLInputElement>('#config-alerta_sem_resposta_min')!.value).toBe('15');
    // Spec 38: max_turnos_ia é da aba Limites e o alerta, da Equipe: cada Salvar manda só o seu campo
    digitar(f, '#config-max_turnos_ia', '50');
    await bombear(f);
    let put = await salvar(f);
    expect(put.request.body).toEqual({ max_turnos_ia: 50 });
    put.flush(config({ max_turnos_ia: 50, alerta_sem_resposta_min: 15 }));
    await bombear(f);
    digitar(f, '#config-alerta_sem_resposta_min', '240');
    await bombear(f);
    put = await salvar(f);
    expect(put.request.body).toEqual({ alerta_sem_resposta_min: 240 });
    put.flush(config({ max_turnos_ia: 50, alerta_sem_resposta_min: 240 }));
    f.destroy();
  });

  const invalidos: [string, string, string][] = [
    ['#config-max_turnos_ia', '1', 'de 2 a 50'],
    ['#config-max_turnos_ia', '51', 'de 2 a 50'],
    ['#config-max_turnos_ia', '', 'de 2 a 50'],
    ['#config-alerta_sem_resposta_min', '0', 'de 1 a 240'],
    ['#config-alerta_sem_resposta_min', '241', 'de 1 a 240'],
    ['#config-alerta_sem_resposta_min', '1,5', 'de 1 a 240'],
  ];
  for (const [seletor, valor, mensagem] of invalidos) {
    it(`${seletor} = "${valor}" é inválido e segura o Salvar`, async () => {
      const f = await abrirConfig();
      digitar(f, seletor, valor);
      await bombear(f);
      expect(el(f).querySelector(seletor)!.getAttribute('aria-invalid')).toBe('true');
      expect(texto(el(f))).toContain(mensagem);
      // Spec 37 (D1): o Salvar fica habilitado, mas nada é enviado
      expect(botao(f, 'Salvar').disabled).toBe(false);
      enviarFormDoTeste(el(f));
      await bombear(f);
      http.expectNone((r) => r.method === 'PUT');
      f.destroy();
    });
  }
});

// -------------------------------------------------------------------------------------------
// Fila "Aguardando atendente"
// -------------------------------------------------------------------------------------------

async function abrirFila(lista: ClienteAguardando[] | null): Promise<ComponentFixture<AguardandoPage>> {
  const f = TestBed.createComponent(AguardandoPage);
  await bombear(f);
  const r = http.expectOne((x) => x.method === 'GET' && x.url === `${BASE}/aguardando`);
  if (lista) r.flush(lista);
  else r.flush({ detail: 'erro' }, { status: 500, statusText: 'x' });
  await bombear(f);
  return f;
}

describe('Spec 07: tela Aguardando atendente', () => {
  it('lista na ordem do servidor, com cliente, número, motivo, espera e link para a conversa', async () => {
    vi.spyOn(Date, 'now').mockReturnValue(Date.parse('2026-10-16T09:25:30'));
    const f = await abrirFila([
      aguardando(10, { alertas_enviados: 2 }),
      aguardando(11, { nome: null, telefone: '554299998888', motivo: 'falhas seguidas do sistema da empresa', desde: '2026-10-16T09:20:00', ultima_mensagem: null }),
    ]);
    const itens = Array.from(el(f).querySelectorAll('ul[aria-label="Clientes aguardando"] li'));
    expect(itens.length).toBe(2);
    expect(texto(itens[0])).toContain('Maria (42 99999-8888)');
    expect(texto(itens[0])).toContain('Número: João - Vendas');
    expect(texto(itens[0])).toContain('Motivo: cliente quer cancelar o pedido');
    expect(texto(itens[0])).toContain('Esperando há 25 min');
    expect(texto(itens[0])).toContain('2 realertas no grupo');
    expect(texto(itens[0])).toContain('Última mensagem: "comprei semana passada e veio com defeito"');
    expect(itens[0].querySelector('a')!.getAttribute('href')).toBe('/atendimento/10');
    expect(texto(itens[1])).toContain('42 9999-8888');
    expect(texto(itens[1])).toContain('Esperando há 5 min');
    expect(texto(itens[1])).not.toContain('realerta');
    expect(texto(itens[1])).not.toContain('Última mensagem');
    f.destroy();
  });

  it('fila vazia', async () => {
    const f = await abrirFila([]);
    expect(texto(el(f))).toContain('Ninguém na fila');
    f.destroy();
  });

  it('erro ao carregar: mensagem e Tentar de novo', async () => {
    const f = await abrirFila(null);
    expect(el(f).querySelector('[role="alert"]')).not.toBeNull();
    botao(f, 'Tentar de novo').click();
    await bombear(f);
    http.expectOne(`${BASE}/aguardando`).flush([aguardando(10)]);
    await bombear(f);
    expect(el(f).querySelectorAll('ul[aria-label="Clientes aguardando"] li').length).toBe(1);
    f.destroy();
  });

  it('a rota fica antes de /atendimento/:id', () => {
    const pai = routes.find((r) => r.path === '' && r.children)!;
    const caminhos = pai.children!.map((r) => r.path);
    expect(caminhos).toContain('atendimento/aguardando');
    expect(caminhos.indexOf('atendimento/aguardando')).toBeLessThan(caminhos.indexOf('atendimento'));
  });

  it('telefoneLegivel e minutosDeEspera', () => {
    expect(telefoneLegivel('5542999998888')).toBe('42 99999-8888');
    expect(telefoneLegivel('554299998888')).toBe('42 9999-8888');
    expect(telefoneLegivel('14155550100')).toBe('14155550100');
    expect(telefoneLegivel('123@lid')).toBe('123@lid');
    const agora = Date.parse('2026-10-16T10:00:00');
    expect(minutosDeEspera('2026-10-16T09:00:01', agora)).toBe(59);
    expect(minutosDeEspera('2026-10-16T10:05:00', agora)).toBe(0);
    expect(minutosDeEspera('não é data', agora)).toBeNull();
  });
});

// -------------------------------------------------------------------------------------------
// Contador no menu
// -------------------------------------------------------------------------------------------

function status(perfil: string): Status {
  return {
    evolution: { estado: 'open' },
    conversas: { total: 1, autorizadas: 1, pendentes: 0 },
    ultima_mensagem_em: null,
    perfil,
  } as Status;
}

async function abrirShell(perfil: string): Promise<ComponentFixture<Shell>> {
  const f = TestBed.createComponent(Shell);
  await bombear(f);
  http.expectOne('/api/status').flush(status(perfil));
  await bombear(f);
  return f;
}

// Spec 18: o menu é o da barra lateral (aside); o topo tem outro nav (administração)
function itensDoMenu(f: ComponentFixture<unknown>): string[] {
  // Spec 38 (D1): cada item tem o rótulo inteiro e o curto (o CSS mostra um dos dois); aqui vale o inteiro
  return Array.from(el(f).querySelectorAll('aside nav a')).map((a) => {
    const contador = texto(a.querySelector('[data-contador]'));
    return `${texto(a.querySelector('.shell__rotulo--longo'))}${contador ? ` ${contador}` : ''}`;
  });
}

describe('Spec 07: contador "Aguardando colaborador" no menu', () => {
  it('ATENDIMENTO: item logo depois de Atendimento, com o contador da fila', async () => {
    const f = await abrirShell('ATENDIMENTO');
    http.expectOne(`${BASE}/aguardando`).flush([aguardando(10), aguardando(11)]);
    await bombear(f);
    const itens = itensDoMenu(f);
    // Spec 14: a Visão geral vem antes de Atendimento
    expect(itens[0]).toBe('Visão geral');
    expect(itens[1]).toBe('Números'); // Spec 38 (D2)
    expect(itens[2]).toBe('Atendimento');
    // Spec 18: "Aguardando atendente" virou "Aguardando colaborador"
    expect(itens[3]).toBe('Aguardando colaborador 2');
    const contador = el(f).querySelector('[data-contador="aguardando"]')!;
    expect(contador.textContent!.trim()).toBe('2');
    const link = Array.from(el(f).querySelectorAll<HTMLAnchorElement>('aside nav a'))[3];
    expect(link.getAttribute('href')).toBe('/atendimento/aguardando');
    // Spec 18: o número vai no aria-label (e no title) do link; o contador visual sai do leitor
    expect(link.getAttribute('aria-label')).toBe('Aguardando colaborador: 2');
    expect(link.getAttribute('title')).toBe('Aguardando colaborador: 2');
    expect(contador.getAttribute('aria-hidden')).toBe('true');
    expect(link.contains(contador)).toBe(true);
    f.destroy();
  });

  it('fila vazia ou erro: item sem contador', async () => {
    const f = await abrirShell('ATENDIMENTO');
    http.expectOne(`${BASE}/aguardando`).flush({ detail: 'x' }, { status: 500, statusText: 'x' });
    await bombear(f);
    expect(itensDoMenu(f)[3]).toBe('Aguardando colaborador');
    expect(el(f).querySelector('[data-contador="aguardando"]')).toBeNull();
    const link = Array.from(el(f).querySelectorAll<HTMLAnchorElement>('aside nav a'))[3];
    expect(link.getAttribute('aria-label')).toBe('Aguardando colaborador');
    f.destroy();
  });

  it('PESSOAL: sem o item e sem consultar a fila', async () => {
    const f = await abrirShell('PESSOAL');
    expect(itensDoMenu(f).some((i) => i.startsWith('Aguardando'))).toBe(false);
    expect(http.match(`${BASE}/aguardando`)).toEqual([]);
    f.destroy();
  });

  it('ao sair, o item some e a fila deixa de ser consultada', async () => {
    const f = await abrirShell('ATENDIMENTO');
    http.expectOne(`${BASE}/aguardando`).flush([aguardando(10)]);
    await bombear(f);
    TestBed.inject(AuthService).sair();
    await bombear(f);
    expect(itensDoMenu(f).some((i) => i.startsWith('Aguardando'))).toBe(false);
    expect(TestBed.inject(AguardandoService).total()).toBeNull();
    f.destroy();
  });
});

// -------------------------------------------------------------------------------------------
// Transferências por motivo: detalhe da conversa e resumo do modo sombra
// -------------------------------------------------------------------------------------------

async function abrirConversa(d: DetalheAtendimento): Promise<ComponentFixture<AtendimentoConversaPage>> {
  const f = TestBed.createComponent(AtendimentoConversaPage);
  f.componentRef.setInput('id', d.conversa_id);
  await bombear(f);
  http.expectOne((r) => r.method === 'GET' && r.url === `${BASE}/conversas/${d.conversa_id}`).flush(d);
  await bombear(f);
  return f;
}

describe('Spec 07: transferências no detalhe da conversa', () => {
  it('automática: "Transferida pelo sistema", eventos com o texto do motivo e a contagem por motivo', async () => {
    const f = await abrirConversa(
      detalhe({
        motivo_transferencia: 'erro_ia',
        eventos: [
          evento(1, { origem: 'ia', dados: { motivo: 'quer cancelar' } }),
          evento(2, { de: 'humano', para: 'ia', origem: 'painel', dados: {} }),
          evento(3),
          evento(4, { de: 'humano', para: 'ia', origem: 'comando', dados: {} }),
          evento(5, { dados: { motivo: 'muitos_turnos' } }),
          evento(6, { de: 'humano', para: 'ia', origem: 'timeout', dados: {} }),
          evento(7),
        ],
      }),
    );
    expect(texto(el(f))).toContain('Transferida pelo sistema: falhas seguidas do sistema da empresa');
    expect(texto(el(f))).not.toContain('Motivo da empresa: erro_ia');
    const lista = Array.from(el(f).querySelectorAll<HTMLTableRowElement>('table[aria-label="Transferências por motivo"] tbody tr')).map(
      // Spec 20: tabela Motivo / Vezes
      (tr) => `${texto(tr.cells[1])}× ${texto(tr.cells[0])}`,
    );
    expect(lista).toEqual([
      '2× falhas seguidas do sistema da empresa',
      '1× quer cancelar',
      '1× muitas respostas automáticas seguidas',
    ]);
    const eventos = Array.from(el(f).querySelectorAll('table[aria-label="Eventos"] tbody tr')).map(texto);
    expect(eventos[2]).toContain('(pelo sistema) · falhas seguidas do sistema da empresa');
    expect(eventos[4]).toContain('(pelo sistema) · muitas respostas automáticas seguidas');
    f.destroy();
  });

  it('pedida pela empresa: continua "Motivo da empresa"; sem transferências, sem a seção', async () => {
    let f = await abrirConversa(detalhe({ motivo_transferencia: 'quer cancelar', eventos: [evento(1, { origem: 'ia', dados: { motivo: 'quer cancelar' } })] }));
    expect(texto(el(f))).toContain('Motivo da empresa: quer cancelar');
    f.destroy();
    f = await abrirConversa(detalhe({ estado: 'ia', aguardando_humano_desde: null, eventos: [] }));
    expect(el(f).querySelector('table[aria-label="Transferências por motivo"]')).toBeNull();
    f.destroy();
  });

  it('motivo da empresa igual a um código aparece como veio; realerta aparece nos eventos', async () => {
    const f = await abrirConversa(
      detalhe({
        motivo_transferencia: 'erro_ia',
        eventos: [
          evento(1, { origem: 'ia', dados: { motivo: 'erro_ia' } }),
          evento(2, { tipo: 'aviso_equipe', de: null, para: null, dados: { realerta: 1, espera_min: 10 } }),
        ],
      }),
    );
    expect(texto(el(f))).toContain('Motivo da empresa: erro_ia');
    expect(texto(el(f))).not.toContain('Transferida pelo sistema');
    const lista = Array.from(el(f).querySelectorAll<HTMLTableRowElement>('table[aria-label="Transferências por motivo"] tbody tr')).map(
      // Spec 20: tabela Motivo / Vezes
      (tr) => `${texto(tr.cells[1])}× ${texto(tr.cells[0])}`,
    );
    expect(lista).toEqual(['1× erro_ia']);
    const eventos = Array.from(el(f).querySelectorAll('table[aria-label="Eventos"] tbody tr')).map(texto);
    expect(eventos[0]).toContain('(pela IA) · erro_ia');
    expect(eventos[1]).toContain('Realerta à equipe no grupo interno');
    f.destroy();
  });

  it('revisão final: sem_telefone do sistema vira o texto da equipe', () => {
    expect(transferenciasPorMotivo([evento(1, { dados: { motivo: 'sem_telefone' } })])).toEqual([
      { motivo: 'cliente sem telefone identificado', vezes: 1 },
    ]);
  });

  it('transferenciasPorMotivo ignora as passagens do atendente, do painel e do bloqueio', () => {
    expect(
      transferenciasPorMotivo([
        evento(1, { origem: 'atendente_mensagem', dados: {} }),
        evento(2, { origem: 'painel', dados: {} }),
        evento(3, { tipo: 'desbloqueado', origem: 'bloqueio', de: 'silenciada', dados: {} }),
        evento(4, { dados: { motivo: 'limite_hora' } }),
        evento(5, { origem: 'ia', dados: {} }),
      ]),
    ).toEqual([
      { motivo: 'limite de respostas por hora', vezes: 1 },
      { motivo: '(sem motivo)', vezes: 1 },
    ]);
  });
});

function resumo(extra: Partial<ResumoSugestoes> = {}): ResumoSugestoes {
  return {
    total: 4,
    responder: 1,
    nao_responder: 1,
    transferir: 1,
    falhas: 1,
    avaliadas: 0,
    boa: 0,
    aceitavel: 0,
    ruim: 0,
    duracao_media_ms: 2000,
    ...extra,
  };
}

async function abrirSombra(r: ResumoSugestoes): Promise<ComponentFixture<SombraPage>> {
  TestBed.inject(SombraService).filtro.set(FILTRO_SOMBRA_VAZIO);
  const f = TestBed.createComponent(SombraPage);
  await bombear(f);
  http.match((x) => x.url === '/api/numeros').forEach((x) => x.flush([numero(2, 'João - Vendas')]));
  http.expectOne((x) => x.method === 'GET' && x.url === `${BASE}/sugestoes`).flush([]);
  http.expectOne((x) => x.method === 'GET' && x.url === `${BASE}/sugestoes/resumo`).flush(r);
  await bombear(f);
  return f;
}

describe('Spec 07: transferências no resumo do modo sombra', () => {
  it('mostra as transferências de verdade por motivo', async () => {
    const f = await abrirSombra(resumo({ transferencias: { empresa: 3, limite_hora: 1, erro_ia: 2, muitos_turnos: 0 } }));
    const linha = texto(el(f).querySelector('[data-resumo="transferencias"]'));
    expect(linha).toContain('pela empresa 3');
    expect(linha).toContain('limite por hora 1');
    expect(linha).toContain('falhas seguidas do sistema da empresa 2');
    expect(linha).toContain('muitas respostas automáticas seguidas 0');
    f.destroy();
  });

  it('backend anterior (sem o campo): sem a linha', async () => {
    const f = await abrirSombra(resumo());
    expect(el(f).querySelector('[data-resumo="transferencias"]')).toBeNull();
    f.destroy();
  });
});
