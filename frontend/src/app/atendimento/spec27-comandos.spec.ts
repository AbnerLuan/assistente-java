// QA da spec 27 (painel), CA27.22: a tag "Comandos" em Números (GET /api/atendimento/comandos, só no
// ATENDIMENTO e com a função da config) e, na configuração do número, o campo Papel, a lista de
// telefones autorizados (incluir, remover, vazio, normalização, inválido, lista cheia), o aviso sem
// gateway, o que fica escondido em Comandos e o PUT só com o que mudou. Ataques: /comandos com erro ou
// fora do contrato, backend anterior sem o campo papel, 409 do servidor na tela, só leitura.
// API sempre simulada (HttpTestingController); telefones sintéticos.
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { provideSpartanHlm } from '@spartan-ng/helm/utils';
import { ConfigAtendimento, Eu, Numero, PerfilInstalacao, Status } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { EuService } from '../core/eu.service';
import { StatusService } from '../core/status.service';
import { Avisos } from '../shared/avisos';
import { of } from 'rxjs';
import { Confirmacao } from '../shared/confirmacao';
import { ConfigNumeroPage, enviarFormDoTeste, LIMITE_AUTORIZADOS, normalizarTelefone } from '../test/harness-config-numero';
import { NumerosPage } from '../numeros/numeros.page';
import { NumerosService } from '../numeros/numeros.service';

@Component({ template: '' })
class Vazio {}

const BASE = '/api/atendimento';
const SEM_GATEWAY = 'Sem o gateway da empresa, este número responde que a criação de tarefas não está disponível.';
const EXPLICACAO = 'Os celulares corporativos cadastrados já podem mandar pedidos. Outros telefones, só os da lista.';

function numero(id: number, extra: Partial<Numero> = {}): Numero {
  return {
    id,
    instancia: `atend-exemplo-${id}`,
    apelido: `Número ${id}`,
    telefone: `55000000000${String(id).padStart(2, '0')}`,
    status: 'conectado',
    status_em: null,
    principal: id === 1,
    ativo: true,
    destino_padrao: null,
    conversas: 0,
    ...extra,
  };
}
const NUMEROS = [numero(1), numero(2), numero(3)];

function config(extra: Partial<ConfigAtendimento> = {}): ConfigAtendimento {
  return {
    numero_id: 2,
    modo: 'desligado',
    agente_id: null,
    limite_diario_usd: null,
    agrupamento_s: 8,
    carencia_s: 120,
    retorno_ia_min: 30,
    horario_json: '{}',
    fuso: 'America/Sao_Paulo',
    max_respostas_hora: 30,
    max_turnos_ia: 12,
    grupo_interno_jid: null,
    alerta_sem_resposta_min: 10,
    mensagem_transferencia: 'Vou chamar um atendente.',
    atualizado_em: '2026-10-20T09:00:00',
    endpoint_configurado: true,
    provedor: 'empresa',
    provedor_configurado: true,
    papel: 'atendimento',
    comandos_autorizados: [],
    gateway_ativo: true,
    ...extra,
  };
}

const comandos = (extra: Partial<ConfigAtendimento> = {}) => config({ papel: 'comandos', ...extra });

class StatusFalso {
  readonly status = signal<Status | null>(null);
  readonly erro = signal(false);
  atualizar = vi.fn();
}

let http: HttpTestingController;

function configurar(perfil: PerfilInstalacao = 'ATENDIMENTO', eu: Eu | 'master' = 'master'): void {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  const status = new StatusFalso();
  status.status.set({
    evolution: { estado: 'open' },
    conversas: { total: 1, autorizadas: 1, pendentes: 0 },
    ultima_mensagem_em: null,
    perfil,
  } as Status);
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: '**', component: Vazio }]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      provideSpartanHlm(),
      { provide: StatusService, useValue: status },
      // Spec 37 (D4): remover telefone autorizado pede confirmação; aqui ela responde "sim"
      { provide: Confirmacao, useValue: { perguntar: vi.fn(() => of(true)) } },
    ],
  });
  http = TestBed.inject(HttpTestingController);
  if (eu === 'master') TestBed.inject(EuService).definirMaster();
  else TestBed.inject(EuService).eu.set(eu);
  TestBed.inject(NumerosService).lista.set([]);
  TestBed.inject(NumerosService).erro.set(null);
}

function usuario(permissoes: Eu['permissoes']): Eu {
  return { tipo: 'usuario', id: 5, login: 'leitor', nome: 'Leitor', trocar_senha: false, permissoes } as Eu;
}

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

function pedidosComandos(): TestRequest[] {
  return http.match((r) => r.method === 'GET' && r.url === `${BASE}/comandos`);
}

afterEach(() => {
  vi.restoreAllMocks();
  localStorage.clear();
});

// -------------------------------------------------------------------------------------------
// Números: a tag "Comandos"
// -------------------------------------------------------------------------------------------

async function abrirNumeros(resposta: unknown | 'erro' | 'sem' = { numero_id: 3, gateway_ativo: true }) {
  const f = TestBed.createComponent(NumerosPage);
  await bombear(f);
  http.match((r) => r.method === 'GET' && r.url === '/api/numeros').forEach((r) => r.flush(NUMEROS));
  const pedidos = pedidosComandos();
  if (resposta !== 'sem') {
    for (const r of pedidos) {
      if (resposta === 'erro') r.flush({ detail: 'falhou' }, { status: 500, statusText: 'x' });
      else r.flush(resposta as object);
    }
  }
  await bombear(f);
  return { f, pedidos };
}

function tagsComandos(f: ComponentFixture<unknown>): string[] {
  return Array.from(el(f).querySelectorAll('[data-papel="comandos"]')).map(
    (t) => t.closest('tr')?.getAttribute('data-numero') ?? '?',
  );
}

describe('Spec 27: tag "Comandos" em Números', () => {
  it('CA27.22 a tag sai só na linha do número de comandos, com a ajuda numeros.comandos', async () => {
    configurar();
    const { f, pedidos } = await abrirNumeros();
    expect(pedidos.length).toBe(1);
    expect(tagsComandos(f)).toEqual(['3']);
    const tag = el(f).querySelector('[data-papel="comandos"]')!;
    expect(texto(tag)).toBe('Comandos');
    expect(tag.closest('tr')!.querySelector('app-ajuda[data-ajuda="numeros.comandos"]')).not.toBeNull();
    f.destroy();
  });

  for (const [nome, resposta] of [
    ['sem número de comandos', { numero_id: null, gateway_ativo: false }],
    ['id que não está na lista', { numero_id: 99, gateway_ativo: true }],
    ['id como texto (fora do contrato)', { numero_id: '3', gateway_ativo: true }],
    ['corpo nulo', null],
    ['erro 500', 'erro'],
  ] as const) {
    it(`CA27.22 ${nome}: nenhuma tag e a lista continua na tela`, async () => {
      configurar();
      const { f } = await abrirNumeros(resposta);
      expect(tagsComandos(f)).toEqual([]);
      expect(el(f).querySelectorAll('tr[data-numero]').length).toBe(3);
      f.destroy();
    });
  }

  it('CA27.22 no PESSOAL e sem a função da config, nem pergunta ao /comandos', async () => {
    configurar('PESSOAL');
    let r = await abrirNumeros('sem');
    expect(r.pedidos).toEqual([]);
    expect(tagsComandos(r.f)).toEqual([]);
    r.f.destroy();
    TestBed.resetTestingModule();
    configurar('ATENDIMENTO', usuario({ numeros: 'editar' }));
    r = await abrirNumeros('sem');
    expect(r.pedidos).toEqual([]);
    r.f.destroy();
  });
});

// -------------------------------------------------------------------------------------------
// Configuração do número: papel e autorizados
// -------------------------------------------------------------------------------------------

async function abrirConfig(c: ConfigAtendimento): Promise<ComponentFixture<ConfigNumeroPage>> {
  const f = TestBed.createComponent(ConfigNumeroPage);
  f.componentRef.setInput('numeroId', c.numero_id);
  await bombear(f);
  http.match((r) => r.url === '/api/numeros').forEach((r) => r.flush(NUMEROS));
  http.expectOne((r) => r.method === 'GET' && r.url === `${BASE}/numeros/${c.numero_id}/config`).flush(c);
  http.match((r) => r.method === 'GET' && r.url === `${BASE}/numeros/${c.numero_id}/bloqueios`).forEach((r) => r.flush([]));
  await bombear(f);
  return f;
}

function $(f: ComponentFixture<unknown>, sel: string): HTMLElement | null {
  return el(f).querySelector<HTMLElement>(sel);
}

function titulos(f: ComponentFixture<unknown>): string[] {
  return Array.from(el(f).querySelectorAll('h3')).map(texto);
}

async function escolherPapel(f: ComponentFixture<unknown>, papel: string): Promise<void> {
  const s = $(f, '#config-papel') as HTMLSelectElement;
  s.value = papel;
  s.dispatchEvent(new Event('change'));
  await bombear(f);
}

async function digitarAutorizado(f: ComponentFixture<unknown>, valor: string): Promise<void> {
  const i = $(f, '#config-autorizado') as HTMLInputElement;
  i.value = valor;
  i.dispatchEvent(new Event('input'));
  await bombear(f);
}

async function incluir(f: ComponentFixture<unknown>, valor: string): Promise<void> {
  await digitarAutorizado(f, valor);
  ($(f, '#config-incluir-autorizado') as HTMLButtonElement).click();
  await bombear(f);
}

function autorizadosNaTela(f: ComponentFixture<unknown>): string[] {
  return Array.from(el(f).querySelectorAll('tr[data-autorizado]')).map((t) => t.getAttribute('data-autorizado')!);
}

async function salvar(f: ComponentFixture<unknown>, id = 2): Promise<TestRequest[]> {
  enviarFormDoTeste(el(f));
  await bombear(f);
  return http.match((r) => r.method === 'PUT' && r.url === `${BASE}/numeros/${id}/config`);
}

// Spec 38 (D8): "Agrupamento das mensagens" virou "Quando a IA responde" e "IA respondendo", "Limites da IA"
const ESCONDIDOS_EM_COMANDOS = ['Modo', 'Quando a IA responde', 'Limites da IA', 'Horário comercial', 'Avisos à equipe'];

describe('Spec 27: configuração do número de comandos', () => {
  beforeEach(() => configurar());

  it('CA27.22 papel atendimento: campo Papel com os dois rótulos, modo e seções do atendimento à vista', async () => {
    const f = await abrirConfig(config());
    const s = $(f, '#config-papel') as HTMLSelectElement;
    expect(Array.from(s.options).map((o) => texto(o))).toEqual(['Atendimento a clientes', 'Comandos de tarefas']);
    expect(s.value).toBe('atendimento');
    expect($(f, 'app-ajuda[data-ajuda="atendimento.config.papel"]')).not.toBeNull();
    expect($(f, '#config-modo')).not.toBeNull();
    for (const t of ESCONDIDOS_EM_COMANDOS) expect(titulos(f)).toContain(t);
    expect($(f, '[data-comandos]')).toBeNull();
    f.destroy();
  });

  it('CA27.22 papel comandos: esconde IA, horário e equipe; mostra a explicação e mantém os bloqueios', async () => {
    const f = await abrirConfig(comandos());
    expect(($(f, '#config-papel') as HTMLSelectElement).value).toBe('comandos');
    // Spec 37 (D8): o Modo continua visível, desabilitado e com a explicação
    expect($(f, '#config-modo')).not.toBeNull();
    expect(($(f, '#config-modo') as HTMLSelectElement).disabled).toBe(true);
    expect(texto($(f, '[data-modo-comandos]'))).toBe('O número de comandos não atende clientes: o modo fica Desligado.');
    for (const t of ESCONDIDOS_EM_COMANDOS.filter((x) => x !== 'Modo')) expect(titulos(f)).not.toContain(t);
    expect(titulos(f)).toContain('Modo'); // Spec 37 (D8): a seção Modo continua, desabilitada
    expect(titulos(f)).toContain('Comandos de tarefas');
    expect(titulos(f)).toContain('Pediu para não ser atendido');
    expect(texto($(f, '#config-comandos-explicacao'))).toBe(EXPLICACAO);
    expect($(f, 'app-como-funciona[data-como-funciona="atendimento.comandos.comoFunciona"]')).not.toBeNull();
    f.destroy();
  });

  it('CA27.22 sem gateway aparece o aviso; com gateway, não', async () => {
    let f = await abrirConfig(comandos({ gateway_ativo: false }));
    expect(texto($(f, '#config-comandos-sem-gateway'))).toBe(SEM_GATEWAY);
    f.destroy();
    f = await abrirConfig(comandos({ gateway_ativo: true }));
    expect($(f, '#config-comandos-sem-gateway')).toBeNull();
    f.destroy();
    // Campo ausente (fora do contrato) conta como sem gateway: o aviso aparece
    const semCampo = comandos();
    delete semCampo.gateway_ativo;
    f = await abrirConfig(semCampo);
    expect($(f, '#config-comandos-sem-gateway')).not.toBeNull();
    f.destroy();
  });

  it('CA27.22 lista vazia: estado vazio e "0 telefones autorizados"', async () => {
    const f = await abrirConfig(comandos({ comandos_autorizados: [] }));
    expect($(f, '[data-sem-autorizados]')).not.toBeNull();
    expect(texto($(f, '[data-contagem-autorizados]'))).toBe('0 telefones autorizados');
    expect(autorizadosNaTela(f)).toEqual([]);
    f.destroy();
  });

  it('CA27.22 incluir normaliza como o servidor, sem repetir, e limpa o campo; remover tira da lista', async () => {
    const f = await abrirConfig(comandos({ comandos_autorizados: ['5500000000011'] }));
    expect(texto($(f, '[data-contagem-autorizados]'))).toBe('1 telefone autorizado');
    await incluir(f, '(42) 99999-0001');
    expect(autorizadosNaTela(f)).toEqual(['5500000000011', '5542999990001']);
    expect(($(f, '#config-autorizado') as HTMLInputElement).value).toBe('');
    // O mesmo telefone em outro formato não repete
    await incluir(f, ' +55 42 99999-0001 ');
    await incluir(f, '+1 415 555 0100');
    expect(autorizadosNaTela(f)).toEqual(['5500000000011', '5542999990001', '14155550100']);
    expect(texto($(f, '[data-contagem-autorizados]'))).toBe('3 telefones autorizados');
    ($(f, 'button[aria-label="Remover 5500000000011 da lista"]') as HTMLButtonElement).click();
    await bombear(f);
    expect(autorizadosNaTela(f)).toEqual(['5542999990001', '14155550100']);
    f.destroy();
  });

  it('CA27.22 Enter no campo inclui o telefone e não envia o formulário', async () => {
    const f = await abrirConfig(comandos());
    await digitarAutorizado(f, '42999990001');
    const i = $(f, '#config-autorizado') as HTMLInputElement;
    const ev = new KeyboardEvent('keydown', { key: 'Enter', cancelable: true });
    i.dispatchEvent(ev);
    await bombear(f);
    expect(autorizadosNaTela(f)).toEqual(['5542999990001']);
    expect(http.match((r) => r.method === 'PUT')).toEqual([]);
    f.destroy();
  });

  for (const invalido of ['abc', '1234567', '5542999990001; x', '+', '1'.repeat(21), '５５４２９９９９９０００１']) {
    it(`CA27.22 telefone inválido "${invalido}": erro ligado ao campo e Incluir desligado`, async () => {
      const f = await abrirConfig(comandos());
      await digitarAutorizado(f, invalido);
      const i = $(f, '#config-autorizado') as HTMLInputElement;
      expect(i.getAttribute('aria-invalid')).toBe('true');
      expect(i.getAttribute('aria-describedby')).toBe('config-autorizado-erro config-autorizado-ajuda');
      expect($(f, '#config-autorizado-erro')).not.toBeNull();
      expect(($(f, '#config-incluir-autorizado') as HTMLButtonElement).disabled).toBe(true);
      // Mesmo forçando o clique, nada entra
      ($(f, '#config-incluir-autorizado') as HTMLButtonElement).click();
      await bombear(f);
      expect(autorizadosNaTela(f)).toEqual([]);
      f.destroy();
    });
  }

  it('CA27.22 campo vazio ou só espaços: sem erro e Incluir desligado', async () => {
    const f = await abrirConfig(comandos());
    for (const v of ['', '   ']) {
      await digitarAutorizado(f, v);
      expect($(f, '#config-autorizado-erro')).toBeNull();
      expect(($(f, '#config-incluir-autorizado') as HTMLButtonElement).disabled).toBe(true);
    }
    f.destroy();
  });

  it(`CA27.22 lista com ${LIMITE_AUTORIZADOS}: Incluir desligado e o aviso de lista cheia`, async () => {
    const cheia = Array.from({ length: LIMITE_AUTORIZADOS }, (_, i) => `55000002${String(i).padStart(5, '0')}`);
    const f = await abrirConfig(comandos({ comandos_autorizados: cheia }));
    expect($(f, '[data-lista-cheia]')).not.toBeNull();
    await digitarAutorizado(f, '5500000399999');
    expect(($(f, '#config-incluir-autorizado') as HTMLButtonElement).disabled).toBe(true);
    expect(autorizadosNaTela(f).length).toBe(LIMITE_AUTORIZADOS);
    f.destroy();
  });

  it('normalizarTelefone bate com a regra do servidor', () => {
    expect(normalizarTelefone('(42) 99999-0001')).toBe('5542999990001');
    expect(normalizarTelefone('4299990001')).toBe('554299990001');
    expect(normalizarTelefone('+1 415 555 0100')).toBe('14155550100');
    expect(normalizarTelefone('(+1) 415 555 0100')).toBe('14155550100');
    expect(normalizarTelefone('1234567')).toBeNull();
    expect(normalizarTelefone('')).toBeNull();
    expect(normalizarTelefone('55 42 9999 ramal')).toBeNull();
  });
});

// -------------------------------------------------------------------------------------------
// PUT só com o que mudou
// -------------------------------------------------------------------------------------------

describe('Spec 27: o PUT da config leva só o que mudou', () => {
  beforeEach(() => configurar());

  it('CA27.22 em Comandos sem mudança: corpo vazio (nem modo nem os campos escondidos)', async () => {
    const f = await abrirConfig(comandos({ comandos_autorizados: ['5500000000011'] }));
    const [put] = await salvar(f);
    expect(put.request.body).toEqual({});
    put.flush(comandos({ comandos_autorizados: ['5500000000011'] }));
    f.destroy();
  });

  it('CA27.22 em Comandos incluindo um telefone: só comandos_autorizados, e a tela aplica a resposta', async () => {
    const f = await abrirConfig(comandos({ comandos_autorizados: ['5500000000011'] }));
    await incluir(f, '42999990001');
    const [put] = await salvar(f);
    expect(put.request.body).toEqual({ comandos_autorizados: ['5500000000011', '5542999990001'] });
    put.flush(comandos({ comandos_autorizados: ['5542999990001'] }));
    await bombear(f);
    expect(autorizadosNaTela(f)).toEqual(['5542999990001']);
    f.destroy();
  });

  it('CA27.22 incluir e remover o mesmo telefone volta ao original: nada da lista no PUT', async () => {
    const f = await abrirConfig(comandos({ comandos_autorizados: ['5500000000011'] }));
    await incluir(f, '42999990001');
    ($(f, 'button[aria-label="Remover 5542999990001 da lista"]') as HTMLButtonElement).click();
    await bombear(f);
    const [put] = await salvar(f);
    expect(put.request.body).toEqual({});
    put.flush(comandos({ comandos_autorizados: ['5500000000011'] }));
    f.destroy();
  });

  it('CA27.22 atendimento → comandos: só o papel, mesmo com campos do atendimento inválidos', async () => {
    const f = await abrirConfig(config());
    const agrupamento = $(f, '#config-agrupamento_s') as HTMLInputElement;
    expect(agrupamento).not.toBeNull();
    agrupamento.value = '9999';
    agrupamento.dispatchEvent(new Event('input'));
    await bombear(f);
    await escolherPapel(f, 'comandos');
    expect(($(f, '#config-modo') as HTMLSelectElement).disabled).toBe(true); // Spec 37 (D8)
    const [put] = await salvar(f);
    expect(put).toBeDefined();
    expect(put.request.body).toEqual({ papel: 'comandos' });
    put.flush(comandos());
    f.destroy();
  });

  it('CA27.22 comandos → atendimento: o papel vai, e o resto como antes (o modo sempre)', async () => {
    const f = await abrirConfig(comandos({ comandos_autorizados: ['5500000000011'] }));
    await escolherPapel(f, 'atendimento');
    expect($(f, '#config-modo')).not.toBeNull();
    // Spec 38: a aba Comandos acompanha o papel salvo (a escolha só vale depois do Salvar)
    const [put] = await salvar(f);
    expect(put.request.body).toEqual({ papel: 'atendimento', modo: 'desligado' });
    put.flush(config({ comandos_autorizados: ['5500000000011'] }));
    f.destroy();
  });

  it('CA27.22 backend anterior (sem papel): sem o campo e o PUT nunca leva papel nem autorizados', async () => {
    const antiga = config();
    delete antiga.papel;
    delete antiga.comandos_autorizados;
    delete antiga.gateway_ativo;
    const f = await abrirConfig(antiga);
    expect($(f, '#config-papel')).toBeNull();
    expect($(f, '[data-comandos]')).toBeNull();
    const [put] = await salvar(f);
    expect(Object.keys(put.request.body as object)).not.toContain('papel');
    expect(Object.keys(put.request.body as object)).not.toContain('comandos_autorizados');
    put.flush(antiga);
    f.destroy();
  });

  it('CA27.22 409 do servidor (outro número já é de comandos) aparece na tela e a tela não trava', async () => {
    const f = await abrirConfig(config());
    await escolherPapel(f, 'comandos');
    const [put] = await salvar(f);
    put.flush({ detail: 'já existe um número de comandos: volte aquele para atendimento antes' }, { status: 409, statusText: 'x' });
    await bombear(f);
    const avisos = TestBed.inject(Avisos)
      .lista()
      .map((a) => `${a.tipo}|${a.mensagem}`);
    expect(avisos.some((a) => a.startsWith('erro|') && a.includes('já existe um número de comandos'))).toBe(true);
    // Pode salvar de novo (o botão não ficou preso em "salvando")
    const [denovo] = await salvar(f);
    expect(denovo).toBeDefined();
    denovo.flush(comandos());
    f.destroy();
  });

  it('CA27.22 só leitura: papel desligado, sem incluir nem remover e sem PUT', async () => {
    TestBed.resetTestingModule();
    configurar('ATENDIMENTO', usuario({ atendimento_config: 'ver', numeros: 'ver' }));
    const f = await abrirConfig(comandos({ comandos_autorizados: ['5500000000011'] }));
    expect(($(f, '#config-papel') as HTMLSelectElement).disabled).toBe(true);
    expect($(f, '#config-autorizado')).toBeNull();
    expect($(f, 'button[aria-label="Remover 5500000000011 da lista"]')).toBeNull();
    expect(autorizadosNaTela(f)).toEqual(['5500000000011']);
    expect(await salvar(f)).toEqual([]);
    f.destroy();
  });
});
