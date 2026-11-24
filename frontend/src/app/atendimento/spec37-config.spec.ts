// Spec 37 na configuração do número: CA37.1 (Salvar habilitado, foco e aviso; o telefone, a data do feriado e o
// jid de bloqueio não disputam o foco), CA37.4 (remover feriado e telefone autorizado pede confirmação),
// CA37.5 ("Só fora do horário" sem horário), CA37.6 (sem grupo interno e a busca automática dos grupos) e
// CA37.7 (papel Comandos: o Modo fica visível e desabilitado). API simulada (HttpTestingController);
// a confirmação é um dublê controlado pelo teste; só dados sintéticos.
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { By } from '@angular/platform-browser';
import { Router, provideRouter, withComponentInputBinding } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { provideSpartanHlm } from '@spartan-ng/helm/utils';
import { Subject } from 'rxjs';
import { ConfigAtendimento, Numero } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { Avisos } from '../shared/avisos';
import { Confirmacao, PerguntaConfirmacao } from '../shared/confirmacao';
import { ConfigNumeroPage, enviarFormDoTeste } from '../test/harness-config-numero';
import { AbaHorario } from '../numeros/numero/aba-horario';
import {
  ROTAS_NUMERO,
  abrirPagina,
  bombear as pbombear,
  q as pq,
  qa as pqa,
  texto as ptexto,
} from '../test/pagina-numero';

@Component({ template: '' })
class Vazio {}

// eslint-disable-next-line @typescript-eslint/no-explicit-any
type Qualquer = any;

const BASE = '/api/atendimento';
const GRUPO = '120363000000000001@g.us';

function config(extra: Partial<ConfigAtendimento> = {}): ConfigAtendimento {
  return {
    numero_id: 2,
    modo: 'ia_primeiro',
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
    mensagem_transferencia: 'Vou chamar um colaborador.',
    atualizado_em: '2026-10-20T09:00:00',
    endpoint_configurado: true,
    provedor: 'empresa',
    provedor_configurado: true,
    papel: 'atendimento',
    comandos_autorizados: [],
    gateway_ativo: true,
    ...extra,
  } as ConfigAtendimento;
}

function numero(status: Numero['status'] = 'conectado'): Numero {
  return {
    id: 2,
    instancia: 'atend-2',
    apelido: 'Loja',
    telefone: null,
    status,
    status_em: null,
    principal: false,
    ativo: true,
    destino_padrao: null,
    conversas: 0,
  };
}

class ConfirmacaoFalsa {
  readonly perguntas: PerguntaConfirmacao[] = [];
  private readonly respostas: Subject<boolean>[] = [];
  perguntar = vi.fn((p: PerguntaConfirmacao) => {
    this.perguntas.push(p);
    const s = new Subject<boolean>();
    this.respostas.push(s);
    return s.asObservable();
  });
  responder(sim: boolean): void {
    const s = this.respostas.shift()!;
    s.next(sim);
    s.complete();
  }
}

let http: HttpTestingController;
let confirmacao: ConfirmacaoFalsa;
let anexado: HTMLElement | null = null;

beforeEach(() => {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  confirmacao = new ConfirmacaoFalsa();
  TestBed.configureTestingModule({
    providers: [
      provideRouter(ROTAS_NUMERO, withComponentInputBinding()),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      provideSpartanHlm(),
      { provide: Confirmacao, useValue: confirmacao },
    ],
  });
  http = TestBed.inject(HttpTestingController);
});

afterEach(() => {
  anexado?.remove();
  anexado = null;
  localStorage.clear();
});

const el = (f: ComponentFixture<unknown>) => f.nativeElement as HTMLElement;
const q = <T extends HTMLElement>(f: ComponentFixture<unknown>, s: string) => el(f).querySelector<T>(s);
const texto = (e: Element | null | undefined) => (e?.textContent ?? '').replace(/\s+/g, ' ').trim();

async function bombear(f: ComponentFixture<unknown>, vezes = 3): Promise<void> {
  for (let i = 0; i < vezes; i++) {
    f.detectChanges();
    await new Promise((r) => setTimeout(r, 0));
  }
  f.detectChanges();
}

const gruposPendentes = (): TestRequest[] =>
  http.match((r) => r.method === 'GET' && r.url === `${BASE}/numeros/2/grupos`);

// numeros: a lista de Números ('erro' simula quem não tem a função Números)
async function abrir(
  c: ConfigAtendimento = config(),
  numeros: Numero[] | 'erro' = [numero()],
): Promise<ComponentFixture<ConfigNumeroPage>> {
  const f = TestBed.createComponent(ConfigNumeroPage);
  anexado = f.nativeElement;
  document.body.appendChild(f.nativeElement);
  f.componentRef.setInput('numeroId', c.numero_id);
  await bombear(f);
  http.match((r) => r.url === '/api/numeros').forEach((r) => {
    if (numeros === 'erro') r.flush({ detail: 'sem acesso' }, { status: 403, statusText: 'Forbidden' });
    else r.flush(numeros);
  });
  http.expectOne((r) => r.method === 'GET' && r.url === `${BASE}/numeros/${c.numero_id}/config`).flush(c);
  http.expectOne((r) => r.method === 'GET' && r.url === `${BASE}/numeros/${c.numero_id}/bloqueios`).flush([]);
  await bombear(f);
  return f;
}

async function digitar(f: ComponentFixture<unknown>, sel: string, valor: string): Promise<void> {
  const i = q<HTMLInputElement>(f, sel)!;
  expect(i, sel).not.toBeNull();
  i.value = valor;
  i.dispatchEvent(new Event('input'));
  await bombear(f);
}

async function escolherModo(f: ComponentFixture<unknown>, modo: string): Promise<void> {
  const s = q<HTMLSelectElement>(f, '#config-modo')!;
  s.value = modo;
  s.dispatchEvent(new Event('change'));
  await bombear(f);
}

async function submeter(f: ComponentFixture<unknown>): Promise<void> {
  enviarFormDoTeste(el(f)); // Spec 38: um formulário por aba; vale o da aba mexida por último
  await bombear(f);
}

// O Salvar da aba que tem o campo (Spec 38: não há mais Salvar no cabeçalho)
const salvarDe = (f: ComponentFixture<unknown>, campo: string) =>
  q(f, campo)!.closest('form')!.querySelector<HTMLButtonElement>('button[type=submit]')!;

// A data do feriado é um input type=date, que não aceita 2026-02-31 pela tela: força o estado da aba Horário
const forcarFeriado = (f: ComponentFixture<unknown>, valor: string) =>
  (f.debugElement.query(By.directive(AbaHorario)).componentInstance as Qualquer).novoFeriado.set(valor);

const nenhumPut = () => http.expectNone((r) => r.method === 'PUT');
const erros = () =>
  TestBed.inject(Avisos)
    .lista()
    .filter((a) => a.tipo === 'erro')
    .map((a) => a.mensagem);

function botaoPor(f: ComponentFixture<unknown>, rotulo: string): HTMLButtonElement | undefined {
  return Array.from(el(f).querySelectorAll<HTMLButtonElement>('button')).find(
    (b) => texto(b) === rotulo || b.getAttribute('aria-label') === rotulo,
  );
}

const SEM_HORARIO = '#config-modo-sem-horario';
const SEM_GRUPO = '#config-modo-sem-grupo';

describe('CA37.1 config do número: Salvar habilitado, foco e aviso', () => {
  it('CA37.1 campo inválido: o Salvar da aba fica habilitado, nada é enviado e o foco vai ao campo', async () => {
    const f = await abrir();
    gruposPendentes();
    await digitar(f, '#config-carencia_s', '99999');
    expect(salvarDe(f, '#config-carencia_s').disabled).toBe(false);
    expect(salvarDe(f, '#config-carencia_s').getAttribute('title')).toBeNull();
    await submeter(f);
    nenhumPut();
    expect(document.activeElement).toBe(q(f, '#config-carencia_s'));
    expect(erros().at(-1)).toMatch(/^Corrija o campo /);
  });

  it('CA37.1 dois campos inválidos: o foco vai ao primeiro da tela', async () => {
    const f = await abrir();
    gruposPendentes();
    await digitar(f, '#config-max_respostas_hora', '0');
    await digitar(f, '#config-agrupamento_s', '1');
    await submeter(f);
    nenhumPut();
    const a = q(f, '#config-agrupamento_s')!;
    const b = q(f, '#config-max_respostas_hora')!;
    const primeiro = a.compareDocumentPosition(b) & Node.DOCUMENT_POSITION_FOLLOWING ? a : b;
    expect(document.activeElement).toBe(primeiro);
  });

  it('CA37.1 feriado digitado errado e fuso inválido: o foco e o aviso vão para o fuso, não para o feriado', async () => {
    const f = await abrir(config({ fuso: '../etc' })); // Spec 38: o fuso é um select; o ruim vem do servidor
    gruposPendentes();
    forcarFeriado(f, '2026-02-31');
    await bombear(f);
    const feriado = q(f, '#config-feriado')!;
    expect(feriado.getAttribute('aria-invalid')).toBe('true'); // o campo está mesmo marcado
    expect(feriado.hasAttribute('data-fora-do-salvar')).toBe(true);
    // O teste só vale se o feriado vier antes do fuso na tela
    expect(feriado.compareDocumentPosition(q(f, '#config-fuso')!) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    q(f, '#config-fuso')!.closest('form')!.dispatchEvent(new Event('submit', { cancelable: true }));
    await bombear(f);
    nenhumPut();
    expect(document.activeElement).toBe(q(f, '#config-fuso'));
    expect(erros().at(-1)).toMatch(/^Corrija o campo /);
    expect(erros().at(-1)).not.toContain('feriado');
  });

  it('CA37.1 feriado digitado errado e o resto válido: o Salvar envia (o feriado é texto ainda não incluído)', async () => {
    const f = await abrir();
    gruposPendentes();
    forcarFeriado(f, '2026-02-31');
    await digitar(f, '#config-carencia_s', '60');
    await submeter(f);
    const put = http.expectOne((r) => r.method === 'PUT');
    expect(put.request.body).toEqual({ carencia_s: 60 }); // Spec 38: só os campos da aba Limites
    put.flush(config({ carencia_s: 60 }));
  });

  it('CA37.1 jid de bloqueio digitado errado não bloqueia o Salvar nem rouba o foco', async () => {
    const f = await abrir(config({ fuso: '../etc' }));
    gruposPendentes();
    await digitar(f, '#bloqueio-jid', 'abc');
    expect(q(f, '#bloqueio-jid')!.hasAttribute('data-fora-do-salvar')).toBe(true);
    q(f, '#config-fuso')!.closest('form')!.dispatchEvent(new Event('submit', { cancelable: true }));
    await bombear(f);
    nenhumPut();
    expect(document.activeElement).toBe(q(f, '#config-fuso'));
  });

  it('CA37.1 durante o envio o Salvar desabilita e mostra "Salvando…"', async () => {
    const f = await abrir();
    gruposPendentes();
    await digitar(f, '#config-carencia_s', '60');
    await submeter(f);
    const put = http.expectOne((r) => r.method === 'PUT');
    expect(texto(salvarDe(f, '#config-carencia_s'))).toContain('Salvando…');
    expect(salvarDe(f, '#config-carencia_s').disabled).toBe(true);
    put.flush(config({ carencia_s: 60 }));
    await bombear(f);
    expect(salvarDe(f, '#config-carencia_s').disabled).toBe(false);
  });
});

describe('CA37.4 config do número: remover feriado e telefone autorizado pede confirmação', () => {
  async function comFeriado(): Promise<ComponentFixture<ConfigNumeroPage>> {
    const f = await abrir(config({ horario_json: JSON.stringify({ feriados: ['2026-12-25'] }) }));
    gruposPendentes();
    return f;
  }

  it('CA37.4 feriado: cancelar mantém a linha e não marca a tela como alterada', async () => {
    const f = await comFeriado();
    botaoPor(f, 'Remover o feriado 25/12/2026')!.click();
    await bombear(f);
    expect(confirmacao.perguntas).toHaveLength(1);
    expect(confirmacao.perguntas[0].titulo).toBe('Remover feriado');
    confirmacao.responder(false);
    await bombear(f);
    expect(texto(q(f, 'table[aria-labelledby="config-titulo-feriados"]'))).toContain('25/12/2026');
    expect(f.componentInstance.alteracoesPendentes()).toBe(false);
    nenhumPut();
  });

  it('CA37.4 feriado: confirmar remove a linha (vale ao salvar)', async () => {
    const f = await comFeriado();
    botaoPor(f, 'Remover o feriado 25/12/2026')!.click();
    await bombear(f);
    confirmacao.responder(true);
    await bombear(f);
    expect(texto(el(f))).toContain('Nenhum feriado.');
    nenhumPut();
    await submeter(f);
    const put = http.expectOne((r) => r.method === 'PUT');
    expect(put.request.body.horario_json).toEqual({});
    put.flush(config());
  });

  it('CA37.4 feriado: dois cliques seguidos no remover não empilham perguntas além da necessária', async () => {
    const f = await comFeriado();
    const b = botaoPor(f, 'Remover o feriado 25/12/2026')!;
    b.click();
    b.click();
    await bombear(f);
    confirmacao.responder(true);
    if (confirmacao.perguntas.length > 1) confirmacao.responder(true);
    await bombear(f);
    expect(texto(el(f))).toContain('Nenhum feriado.');
  });

  it('CA37.4 telefone autorizado (Comandos): cancelar mantém, confirmar remove', async () => {
    const f = await abrir(config({ papel: 'comandos', comandos_autorizados: ['5542999990001'] }));
    expect(q(f, '[data-contagem-autorizados]')).not.toBeNull();
    const remover = () => q<HTMLButtonElement>(f, 'button[aria-label="Remover 5542999990001 da lista"]')!;
    remover().click();
    await bombear(f);
    expect(confirmacao.perguntas).toHaveLength(1);
    expect(confirmacao.perguntas[0].titulo).toBe('Remover telefone autorizado');
    confirmacao.responder(false);
    await bombear(f);
    expect(texto(q(f, '[data-contagem-autorizados]'))).toBe('1 telefone autorizado');
    remover().click();
    await bombear(f);
    confirmacao.responder(true);
    await bombear(f);
    expect(texto(q(f, '[data-contagem-autorizados]'))).toBe('0 telefones autorizados');
  });

  it('CA37.4 telefone em Comandos digitado errado não impede o Salvar do papel', async () => {
    const f = await abrir(config({ papel: 'comandos', comandos_autorizados: [] }));
    await digitar(f, '#config-autorizado', 'abc');
    expect(q(f, '#config-autorizado')!.hasAttribute('data-fora-do-salvar')).toBe(true);
    await submeter(f);
    const put = http.expectOne((r) => r.method === 'PUT');
    put.flush(config({ papel: 'comandos' }));
  });
});

describe('CA37.5 config do número: "Só fora do horário" sem horário', () => {
  // Spec 38 (D7): os alertas de dependência passaram para o cabeçalho da página do número e valem sobre o
  // que está SALVO (não reagem mais ao seletor antes do Salvar). Por isso estes testes abrem a página.
  const pagina = (c: ConfigAtendimento, aba = 'quem-responde') =>
    abrirPagina(http, `/numeros/2/${aba}`, { configs: { 2: c }, numeros: [numero()], grupos: [{ jid: GRUPO, nome: 'Equipe' }] });
  const alertaH = (h: RouterTestingHarness) => pq(h, SEM_HORARIO);

  it('CA37.5 sem nenhuma faixa: o alerta da D5 aparece no cabeçalho da página, com o link', async () => {
    const h = await pagina(config({ modo: 'so_fora_do_horario' }));
    const alerta = alertaH(h)!;
    expect(alerta).not.toBeNull();
    expect(ptexto(alerta)).toContain('Sem horário cadastrado: a IA responde a qualquer hora.');
    expect(ptexto(pq(h, '[data-ir-horario]'))).toBe('Configure o horário comercial');
    // Cabeçalho: fora do formulário da aba
    expect(alerta.closest('form')).toBeNull();
  });

  it('CA37.5 o link leva à aba Horário e não marca alteração', async () => {
    const h = await pagina(config({ modo: 'so_fora_do_horario' }));
    pq<HTMLAnchorElement>(h, '[data-ir-horario]')!.click();
    await pbombear(h);
    expect(TestBed.inject(Router).url).toBe('/numeros/2/horario');
    expect(pq(h, '#aba-horario-form')).not.toBeNull();
    expect(pq(h, '[data-alteracoes-pendentes]')).toBeNull();
  });

  it('CA37.5 basta uma faixa num dia (qualquer dia) para o alerta sumir', async () => {
    const horario = JSON.stringify({ sab: [['09:00', '12:00']] });
    const h = await pagina(config({ modo: 'so_fora_do_horario', horario_json: horario }));
    expect(alertaH(h)).toBeNull();
  });

  it('CA37.5 salvar uma faixa tira o alerta; salvar sem a última o traz de volta', async () => {
    const h = await pagina(config({ modo: 'so_fora_do_horario' }), 'horario');
    expect(alertaH(h)).not.toBeNull();
    pqa<HTMLButtonElement>(h, 'button').find((b) => b.getAttribute('aria-label') === 'Adicionar faixa em Segunda')!.click();
    await pbombear(h);
    expect(alertaH(h)).not.toBeNull(); // ainda não salvou
    pq<HTMLFormElement>(h, '#aba-horario-form')!.dispatchEvent(new Event('submit', { cancelable: true }));
    await pbombear(h);
    const horario = JSON.stringify({ seg: [['08:00', '18:00']] });
    http.expectOne((r) => r.method === 'PUT').flush(config({ modo: 'so_fora_do_horario', horario_json: horario }));
    await pbombear(h);
    expect(alertaH(h)).toBeNull();
    pqa<HTMLButtonElement>(h, 'button').find((b) => b.getAttribute('aria-label') === 'Remover a faixa 1 de Segunda')!.click();
    await pbombear(h);
    pq<HTMLFormElement>(h, '#aba-horario-form')!.dispatchEvent(new Event('submit', { cancelable: true }));
    await pbombear(h);
    http.expectOne((r) => r.method === 'PUT').flush(config({ modo: 'so_fora_do_horario' }));
    await pbombear(h);
    expect(alertaH(h)).not.toBeNull();
  });

  it('CA37.5 só feriados, sem faixa nenhuma, continua sem horário (alerta visível)', async () => {
    const h = await pagina(config({ modo: 'so_fora_do_horario', horario_json: JSON.stringify({ feriados: ['2026-12-25'] }) }));
    expect(alertaH(h)).not.toBeNull();
  });

  for (const m of ['desligado', 'sombra', 'humano_primeiro', 'ia_primeiro'] as const) {
    it(`CA37.5 no modo ${m} o alerta não aparece`, async () => {
      const h = await pagina(config({ modo: m }));
      expect(alertaH(h)).toBeNull();
    });
  }


  it('CA37.5 não bloqueia o Salvar: o PUT sai com o modo', async () => {
    const f = await abrir(config({ modo: 'desligado' }));
    gruposPendentes();
    await escolherModo(f, 'so_fora_do_horario');
    expect(salvarDe(f, '#config-modo').disabled).toBe(false);
    await submeter(f);
    // ligar a IA pede a confirmação da spec 32
    if (confirmacao.perguntas.length) {
      confirmacao.responder(true);
      await bombear(f);
    }
    const put = http.expectOne((r) => r.method === 'PUT');
    expect(put.request.body.modo).toBe('so_fora_do_horario');
    put.flush(config({ modo: 'so_fora_do_horario' }));
  });
});

describe('CA37.6 config do número: sem grupo interno e busca automática dos grupos', () => {
  // Spec 38 (D7): o alerta de grupo vive no cabeçalho da página e vale sobre a configuração salva.
  const paginaG = (c: ConfigAtendimento, aba = 'quem-responde') =>
    abrirPagina(http, `/numeros/2/${aba}`, { configs: { 2: c }, numeros: [numero()], grupos: [{ jid: GRUPO, nome: 'Equipe' }] });

  for (const m of ['ia_primeiro', 'humano_primeiro', 'so_fora_do_horario'] as const) {
    it(`CA37.6 modo ${m}, sem grupo: o alerta da D7 aparece`, async () => {
      const h = await paginaG(config({ modo: m, horario_json: JSON.stringify({ seg: [['08:00', '18:00']] }) }));
      expect(ptexto(pq(h, SEM_GRUPO))).toContain('Sem grupo interno: as transferências só aparecem no painel');
      expect(pq(h, '[data-ir-equipe]')).not.toBeNull();
    });
  }

  for (const m of ['desligado', 'sombra'] as const) {
    it(`CA37.6 ${m} não transfere: sem alerta`, async () => {
      const h = await paginaG(config({ modo: m }));
      expect(pq(h, SEM_GRUPO)).toBeNull();
    });
  }

  it('CA37.6 com grupo salvo o alerta some', async () => {
    const h = await paginaG(config({ modo: 'ia_primeiro', grupo_interno_jid: GRUPO }));
    expect(pq(h, SEM_GRUPO)).toBeNull();
  });

  it('CA37.6 salvar um grupo tira o alerta; salvar "Nenhum" o traz de volta', async () => {
    const h = await paginaG(config({ modo: 'ia_primeiro' }), 'equipe');
    expect(pq(h, SEM_GRUPO)).not.toBeNull();
    const s = pq<HTMLSelectElement>(h, '#config-grupo_interno_jid')!;
    s.value = GRUPO;
    s.dispatchEvent(new Event('change'));
    await pbombear(h);
    pq<HTMLFormElement>(h, '#aba-equipe-form')!.dispatchEvent(new Event('submit', { cancelable: true }));
    await pbombear(h);
    http.expectOne((r) => r.method === 'PUT').flush(config({ modo: 'ia_primeiro', grupo_interno_jid: GRUPO }));
    await pbombear(h);
    expect(pq(h, SEM_GRUPO)).toBeNull();
    s.value = '';
    s.dispatchEvent(new Event('change'));
    await pbombear(h);
    pq<HTMLFormElement>(h, '#aba-equipe-form')!.dispatchEvent(new Event('submit', { cancelable: true }));
    await pbombear(h);
    http.expectOne((r) => r.method === 'PUT').flush(config({ modo: 'ia_primeiro', grupo_interno_jid: null }));
    await pbombear(h);
    expect(pq(h, SEM_GRUPO)).not.toBeNull();
  });

  it('CA37.6 número conectado: os grupos são buscados sozinhos, uma vez', async () => {
    const f = await abrir();
    const pedidos = gruposPendentes();
    expect(pedidos).toHaveLength(1);
    pedidos[0].flush([{ jid: GRUPO, nome: 'Equipe Vendas' }]);
    await bombear(f);
    expect(Array.from(el(f).querySelectorAll('#config-grupo_interno_jid option')).map(texto)).toEqual([
      'Nenhum (só o painel)',
      'Equipe Vendas',
    ]);
    await bombear(f, 5);
    expect(gruposPendentes()).toEqual([]);
  });

  it('CA37.6 número desconectado: nenhuma busca, o texto da D7, select desabilitado e sem botão de buscar', async () => {
    const f = await abrir(config(), [numero('desconectado')]);
    expect(gruposPendentes()).toEqual([]);
    expect(texto(q(f, '#config-grupo-ajuda'))).toBe('Conecte o número para escolher o grupo.');
    expect(q<HTMLSelectElement>(f, '#config-grupo_interno_jid')!.disabled).toBe(true);
    expect(q(f, '#config-buscar-grupos')).toBeNull();
    await bombear(f, 5);
    expect(gruposPendentes()).toEqual([]);
  });

  it('CA37.6 status "conectando" também não é conectado: sem busca', async () => {
    const f = await abrir(config(), [numero('conectando')]);
    expect(gruposPendentes()).toEqual([]);
    expect(texto(q(f, '#config-grupo-ajuda'))).toBe('Conecte o número para escolher o grupo.');
  });

  it('CA37.6 desconectado com grupo salvo: o grupo aparece como "Grupo salvo" e o Salvar não o troca', async () => {
    const f = await abrir(config({ grupo_interno_jid: GRUPO }), [numero('desconectado')]);
    const opcoes = Array.from(el(f).querySelectorAll<HTMLOptionElement>('#config-grupo_interno_jid option'));
    expect(opcoes.map(texto)).toEqual(['Nenhum (só o painel)', 'Grupo salvo']);
    expect(q<HTMLSelectElement>(f, '#config-grupo_interno_jid')!.value).toBe(GRUPO);
    await digitar(f, '#config-carencia_s', '60');
    await submeter(f);
    const put = http.expectOne((r) => r.method === 'PUT');
    expect(put.request.body).not.toHaveProperty('grupo_interno_jid');
    put.flush(config({ carencia_s: 60, grupo_interno_jid: GRUPO }));
  });

  it('CA37.6 sem a lista de Números (sem permissão): não sabe a conexão, não busca sozinha e deixa a busca manual', async () => {
    const f = await abrir(config(), 'erro');
    expect(gruposPendentes()).toEqual([]);
    expect(q(f, '#config-buscar-grupos')).not.toBeNull();
    expect(q<HTMLSelectElement>(f, '#config-grupo_interno_jid')!.disabled).toBe(false);
  });

  it('CA37.6 a busca automática que falha (502) mostra o erro, o resto da tela segue e não tenta de novo sozinha', async () => {
    const f = await abrir();
    gruposPendentes().forEach((r) => r.flush({ ok: false, erro: 'evolution_indisponivel' }, { status: 502, statusText: 'x' }));
    await bombear(f);
    expect(q(f, '#config-grupo-erro')).not.toBeNull();
    expect(salvarDe(f, '#config-grupo_interno_jid').disabled).toBe(false);
    await bombear(f, 5);
    expect(gruposPendentes()).toEqual([]);
  });

  it('CA37.6 o número de comandos não busca grupos', async () => {
    await abrir(config({ papel: 'comandos' }));
    expect(gruposPendentes()).toEqual([]);
  });
});

describe('CA37.7 config do número: papel Comandos mantém o Modo visível e desabilitado', () => {
  it('CA37.7 número de comandos: o seletor de Modo existe, está desabilitado e mostra Desligado', async () => {
    const f = await abrir(config({ papel: 'comandos', modo: 'desligado' }));
    const s = q<HTMLSelectElement>(f, '#config-modo')!;
    expect(s).not.toBeNull();
    expect(s.disabled).toBe(true);
    expect(s.value).toBe('desligado');
    expect(texto(q(f, '[data-modo-comandos]'))).toBe('O número de comandos não atende clientes: o modo fica Desligado.');
    expect(Array.from(el(f).querySelectorAll('h3')).map(texto)).toContain('Modo');
  });

  it('CA37.7 modo guardado diferente de desligado: continua exibindo Desligado e sem os alertas de horário e grupo', async () => {
    const h = await abrirPagina(http, '/numeros/2/quem-responde', {
      configs: { 2: config({ papel: 'comandos', modo: 'so_fora_do_horario' }) },
      numeros: [numero()],
    });
    expect(pq<HTMLSelectElement>(h, '#config-modo')!.value).toBe('desligado');
    expect(pq(h, SEM_HORARIO)).toBeNull();
    expect(pq(h, SEM_GRUPO)).toBeNull();
  });

  it('CA37.7 ao escolher o papel Comandos na tela, o Modo não some: fica desabilitado com a explicação', async () => {
    const f = await abrir(config({ papel: 'atendimento', modo: 'ia_primeiro' }));
    gruposPendentes();
    expect(q<HTMLSelectElement>(f, '#config-modo')!.disabled).toBe(false);
    expect(q(f, '[data-modo-comandos]')).toBeNull();
    const papel = q<HTMLSelectElement>(f, '#config-papel')!;
    papel.value = 'comandos';
    papel.dispatchEvent(new Event('change'));
    await bombear(f);
    expect(q<HTMLSelectElement>(f, '#config-modo')!.disabled).toBe(true);
    expect(q(f, '[data-modo-comandos]')).not.toBeNull();
  });

  it('CA37.7 voltando ao papel de atendimento, o Modo reabilita e a explicação some', async () => {
    const f = await abrir(config({ papel: 'comandos' }));
    const papel = q<HTMLSelectElement>(f, '#config-papel')!;
    papel.value = 'atendimento';
    papel.dispatchEvent(new Event('change'));
    await bombear(f);
    expect(q<HTMLSelectElement>(f, '#config-modo')!.disabled).toBe(false);
    expect(q(f, '[data-modo-comandos]')).toBeNull();
  });

  it('CA37.7 o seletor desabilitado fica ligado à explicação (acessibilidade): o id citado existe', async () => {
    const f = await abrir(config({ papel: 'comandos' }));
    const ids = (q(f, '#config-modo')!.getAttribute('aria-describedby') ?? '').split(' ');
    for (const id of ids) expect(el(f).querySelector(`#${id}`), id).not.toBeNull();
  });
});
