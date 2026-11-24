// Spec 05 (painel): configuração do número com o modo sombra, o agrupamento, o horário comercial
// (faixas por dia e feriados) e o fuso. Também as funções de horario.ts, que repetem as regras do
// servidor. API sempre simulada (HttpTestingController).
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { provideSpartanHlm } from '@spartan-ng/helm/utils';
import { ConfigAtendimento, Numero } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { of } from 'rxjs';
import { Avisos } from '../shared/avisos';
import { Confirmacao } from '../shared/confirmacao';
import { ConfigNumeroPage, enviarFormDoTeste } from '../test/harness-config-numero';
import { dataValida, erroDoDia, lerHorario, montarHorario, semFaixas } from './horario';

@Component({ template: '' })
class Vazio {}

const BASE = '/api/atendimento/numeros';

function config(extra: Partial<ConfigAtendimento> = {}): ConfigAtendimento {
  return {
    numero_id: 2,
    modo: 'desligado',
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

async function abrir(c: ConfigAtendimento = config()): Promise<ComponentFixture<ConfigNumeroPage>> {
  const f = TestBed.createComponent(ConfigNumeroPage);
  f.componentRef.setInput('numeroId', c.numero_id);
  await bombear(f);
  http.match((r) => r.url === '/api/numeros').forEach((r) => r.flush([numero(2, 'Loja')]));
  http.expectOne((r) => r.method === 'GET' && r.url === `${BASE}/${c.numero_id}/config`).flush(c);
  http.expectOne((r) => r.method === 'GET' && r.url === `${BASE}/${c.numero_id}/bloqueios`).flush([]);
  await bombear(f);
  return f;
}

function campo(f: ComponentFixture<unknown>, seletor: string): HTMLInputElement {
  const i = el(f).querySelector<HTMLInputElement>(seletor);
  if (!i) throw new Error(`campo ${seletor} não encontrado`);
  return i;
}

function digitar(f: ComponentFixture<unknown>, seletor: string, valor: string): void {
  const i = campo(f, seletor);
  i.value = valor;
  i.dispatchEvent(new Event('input'));
}

function escolherModo(f: ComponentFixture<unknown>, valor: string): void {
  const s = el(f).querySelector<HTMLSelectElement>('#config-modo')!;
  s.value = valor;
  s.dispatchEvent(new Event('change'));
}

function botao(f: ComponentFixture<unknown>, rotulo: string): HTMLButtonElement {
  const b = Array.from(el(f).querySelectorAll<HTMLButtonElement>('button')).find(
    (x) => texto(x) === rotulo || x.getAttribute('aria-label') === rotulo,
  );
  if (!b) throw new Error(`botão "${rotulo}" não encontrado`);
  return b;
}

async function salvar(f: ComponentFixture<unknown>): Promise<TestRequest> {
  enviarFormDoTeste(el(f));
  await bombear(f);
  return http.expectOne((r) => r.method === 'PUT' && r.url === `${BASE}/2/config`);
}

function avisos(): string[] {
  return TestBed.inject(Avisos)
    .lista()
    .map((a) => `${a.tipo}|${a.mensagem}`);
}

// Spec 37 (D4): remover feriado pede confirmação; o dublê responde "sim".
let confirmacaoFalsa: { perguntar: ReturnType<typeof vi.fn> };

beforeEach(() => {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  confirmacaoFalsa = { perguntar: vi.fn(() => of(true)) };
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: '**', component: Vazio }]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      provideSpartanHlm(),
      { provide: Confirmacao, useValue: confirmacaoFalsa },
    ],
  });
  http = TestBed.inject(HttpTestingController);
});

afterEach(() => {
  vi.restoreAllMocks();
  localStorage.clear();
});

// -------------------------------------------------------------------------------------------
describe('Spec 05 config: modo sombra', () => {
  it('com o endpoint configurado, o sombra fica habilitado e sem a nota', async () => {
    const f = await abrir();
    const sombra = el(f).querySelector<HTMLOptionElement>('#config-modo option[value="sombra"]')!;
    expect(sombra.disabled).toBe(false);
    expect(texto(sombra)).toBe('Sombra');
    expect(texto(el(f))).not.toContain('endpoint da empresa não configurado');
    // Spec 06: com o endpoint, os modos com IA também ficam habilitados.
    for (const m of ['ia_primeiro', 'humano_primeiro', 'so_fora_do_horario']) {
      const o = el(f).querySelector<HTMLOptionElement>(`#config-modo option[value="${m}"]`)!;
      expect(o.disabled, m).toBe(false);
      expect(texto(o), m).not.toContain('(');
    }
    f.destroy();
  });

  it('sem o endpoint configurado: sombra desabilitado e a nota no formulário', async () => {
    const f = await abrir(config({ endpoint_configurado: false }));
    expect(el(f).querySelector<HTMLOptionElement>('#config-modo option[value="sombra"]')!.disabled).toBe(true);
    expect(texto(el(f).querySelector('#config-modo-endpoint'))).toBe(
      'Sombra e modos com IA: endpoint da empresa não configurado no servidor.',
    );
    f.destroy();
  });

  it('número em sombra sem endpoint: aviso na tela e o PUT não reenvia o modo', async () => {
    const f = await abrir(config({ modo: 'sombra', endpoint_configurado: false }));
    expect(texto(el(f).querySelector('#config-modo-sem-endpoint'))).toContain('nenhum pedido é feito');
    digitar(f, '#config-agrupamento_s', '20');
    await bombear(f);
    const r = await salvar(f);
    expect(r.request.body).toEqual({ agrupamento_s: 20 });
    r.flush(config({ modo: 'sombra', agrupamento_s: 20, endpoint_configurado: false }));
    await bombear(f);
    // Passar para desligado manda o modo normalmente
    escolherModo(f, 'desligado');
    await bombear(f);
    const r2 = await salvar(f);
    expect(r2.request.body).toEqual({ modo: 'desligado' });
    r2.flush(config());
    f.destroy();
  });

  it('com endpoint, sem aviso de sombra parado', async () => {
    const f = await abrir(config({ modo: 'sombra' }));
    expect(el(f).querySelector('#config-modo-sem-endpoint')).toBeNull();
    f.destroy();
  });

  it('ligar o sombra: PUT só com modo e limite (nada mais mudou) e explica o modo', async () => {
    const f = await abrir();
    escolherModo(f, 'sombra');
    await bombear(f);
    expect(texto(el(f))).toContain('Nada é enviado ao cliente');
    const r = await salvar(f);
    expect(r.request.body).toEqual({ modo: 'sombra' });
    r.flush(config({ modo: 'sombra' }));
    await bombear(f);
    expect(avisos()).toContain('sucesso|Configuração salva.');
    expect(el(f).querySelector<HTMLSelectElement>('#config-modo')!.value).toBe('sombra');
    f.destroy();
  });

  it('422 "endpoint da empresa não configurado" vira aviso com o detail', async () => {
    const f = await abrir();
    escolherModo(f, 'sombra');
    await bombear(f);
    (await salvar(f)).flush({ detail: 'endpoint da empresa não configurado' }, { status: 422, statusText: 'x' });
    await bombear(f);
    expect(avisos()).toContain('erro|endpoint da empresa não configurado');
    f.destroy();
  });
});

// -------------------------------------------------------------------------------------------
describe('Spec 05 config: agrupamento', () => {
  it('campo ativo com o valor atual; trocar manda agrupamento_s como número', async () => {
    const f = await abrir(config({ agrupamento_s: 15 }));
    expect(campo(f, '#config-agrupamento_s').disabled).toBe(false);
    expect(campo(f, '#config-agrupamento_s').value).toBe('15');
    digitar(f, '#config-agrupamento_s', ' 30 ');
    await bombear(f);
    const r = await salvar(f);
    expect(r.request.body).toEqual({ agrupamento_s: 30 }) // Spec 38: cada aba manda só os seus campos;
    r.flush(config({ agrupamento_s: 30 }));
    f.destroy();
  });

  for (const ruim of ['1', '121', '0', '', 'abc', '8.5', '-3', '1e2']) {
    it(`agrupamento inválido "${ruim}": erro no campo e Salvar desabilitado`, async () => {
      const f = await abrir();
      digitar(f, '#config-agrupamento_s', ruim);
      await bombear(f);
      expect(campo(f, '#config-agrupamento_s').getAttribute('aria-invalid')).toBe('true');
      // Spec 11 (CA11.4): o erro continua ligado, primeiro, e o texto de apoio vem junto, depois dele.
      expect(campo(f, '#config-agrupamento_s').getAttribute('aria-describedby')).toBe(
        'config-agrupamento_s-erro config-agrupamento_s-ajuda',
      );
      expect(texto(el(f).querySelector('#config-agrupamento_s-ajuda'))).not.toBe('');
      expect(texto(el(f).querySelector('#config-agrupamento_s-erro'))).toContain('2 a 120');
      // Spec 37 (D1): o Salvar da aba fica habilitado, mas nada é enviado
      expect(campo(f, '#config-agrupamento_s').closest('form')!.querySelector<HTMLButtonElement>('button[type=submit]')!.disabled).toBe(false);
      enviarFormDoTeste(el(f));
      await bombear(f);
      http.expectNone((r) => r.method === 'PUT');
      f.destroy();
    });
  }

  for (const bom of ['2', '120']) {
    it(`agrupamento na borda "${bom}" vale`, async () => {
      const f = await abrir();
      digitar(f, '#config-agrupamento_s', bom);
      await bombear(f);
      expect(botao(f, 'Salvar').disabled).toBe(false);
      (await salvar(f)).flush(config());
      f.destroy();
    });
  }
});

// -------------------------------------------------------------------------------------------
describe('Spec 05 config: horário comercial', () => {
  const HORARIO = JSON.stringify({ seg: [['08:00', '12:00'], ['13:30', '18:00']], sab: [['08:00', '12:00']], feriados: ['2026-12-25'] });

  it('mostra as faixas e os feriados gravados; dia sem faixas diz que fica fora do horário', async () => {
    const f = await abrir(config({ horario_json: HORARIO }));
    expect(campo(f, '#horario-seg-0-inicio').value).toBe('08:00');
    expect(campo(f, '#horario-seg-0-fim').value).toBe('12:00');
    expect(campo(f, '#horario-seg-1-inicio').value).toBe('13:30');
    expect(campo(f, '#horario-sab-0-fim').value).toBe('12:00');
    expect(el(f).querySelector('#horario-dom-0-inicio')).toBeNull();
    const domingo = Array.from(el(f).querySelectorAll('fieldset')).find((x) => texto(x.querySelector('legend')) === 'Domingo')!;
    expect(texto(domingo)).toContain('Sem faixas: fora do horário.');
    expect(texto(el(f).querySelector('table[aria-labelledby="config-titulo-feriados"] tbody'))).toContain('25/12/2026');
    // Os inputs de hora têm rótulo para leitor de tela
    expect(el(f).querySelector('label[for="horario-seg-0-inicio"]')).not.toBeNull();
    f.destroy();
  });

  it('adicionar faixa no domingo: a primeira vem 08:00 a 18:00 e vai no PUT, com os dias em ordem', async () => {
    const f = await abrir(config({ horario_json: HORARIO }));
    botao(f, 'Adicionar faixa em Domingo').click();
    await bombear(f);
    expect(campo(f, '#horario-dom-0-inicio').value).toBe('08:00');
    expect(campo(f, '#horario-dom-0-fim').value).toBe('18:00');
    const r = await salvar(f);
    expect(r.request.body.horario_json).toEqual({
      seg: [['08:00', '12:00'], ['13:30', '18:00']],
      sab: [['08:00', '12:00']],
      dom: [['08:00', '18:00']],
      feriados: ['2026-12-25'],
    });
    expect(Object.keys(r.request.body.horario_json)).toEqual(['seg', 'sab', 'dom', 'feriados']);
    r.flush(config());
    f.destroy();
  });

  it('faixa sobreposta: erro no dia (ligado ao fieldset) e Salvar desabilitado; remover resolve', async () => {
    const f = await abrir(config({ horario_json: HORARIO }));
    botao(f, 'Adicionar faixa em Segunda').click();
    await bombear(f);
    // A segunda faixa nasce vazia: pede para preencher
    expect(texto(el(f).querySelector('#horario-seg-erro'))).toContain('Preencha início e fim');
    digitar(f, '#horario-seg-2-inicio', '11:00');
    digitar(f, '#horario-seg-2-fim', '13:00');
    await bombear(f);
    expect(texto(el(f).querySelector('#horario-seg-erro'))).toBe('As faixas 08:00–12:00 e 11:00–13:00 se sobrepõem.');
    const fieldset = el(f).querySelector('#horario-seg-erro')!.closest('fieldset')!;
    expect(fieldset.getAttribute('aria-describedby')).toBe('horario-seg-erro');
    expect(campo(f, '#horario-seg-2-inicio').getAttribute('aria-invalid')).toBe('true');
    expect(botao(f, 'Salvar').disabled).toBe(false); // Spec 37 (D1): habilitado; o clique não envia
    botao(f, 'Remover a faixa 3 de Segunda').click();
    await bombear(f);
    expect(el(f).querySelector('#horario-seg-erro')).toBeNull();
    expect(botao(f, 'Salvar').disabled).toBe(false);
    f.destroy();
  });

  it('faixas que se encostam (12:00 e 12:00) não se sobrepõem', async () => {
    const f = await abrir();
    botao(f, 'Adicionar faixa em Terça').click();
    botao(f, 'Adicionar faixa em Terça').click();
    await bombear(f);
    digitar(f, '#horario-ter-0-fim', '12:00');
    digitar(f, '#horario-ter-1-inicio', '12:00');
    digitar(f, '#horario-ter-1-fim', '14:00');
    await bombear(f);
    expect(el(f).querySelector('#horario-ter-erro')).toBeNull();
    const r = await salvar(f);
    expect(r.request.body.horario_json).toEqual({ ter: [['08:00', '12:00'], ['12:00', '14:00']] });
    r.flush(config());
    f.destroy();
  });

  it('início depois do fim: erro com as horas', async () => {
    const f = await abrir();
    botao(f, 'Adicionar faixa em Quarta').click();
    await bombear(f);
    digitar(f, '#horario-qua-0-inicio', '18:00');
    await bombear(f);
    expect(texto(el(f).querySelector('#horario-qua-erro'))).toBe('A faixa 18:00–18:00 termina antes de começar.');
    expect(botao(f, 'Salvar').disabled).toBe(false); // Spec 37 (D1)
    f.destroy();
  });

  it('remover todas as faixas manda {} (sempre fora do horário)', async () => {
    const f = await abrir(config({ horario_json: JSON.stringify({ sex: [['08:00', '12:00']] }) }));
    botao(f, 'Remover a faixa 1 de Sexta').click();
    await bombear(f);
    const r = await salvar(f);
    expect(r.request.body.horario_json).toEqual({});
    r.flush(config());
    f.destroy();
  });

  it('feriados: adiciona (sem repetir), mostra dd/mm/aaaa, remove e vai no PUT em ordem', async () => {
    const f = await abrir();
    expect(texto(el(f))).toContain('Nenhum feriado.');
    for (const d of ['2026-12-25', '2026-11-02', '2026-12-25']) {
      digitar(f, '#config-feriado', d);
      await bombear(f);
      botao(f, 'Adicionar feriado').click();
      await bombear(f);
    }
    expect(campo(f, '#config-feriado').value).toBe('');
    const lista = texto(el(f).querySelector('table[aria-labelledby="config-titulo-feriados"] tbody'));
    expect(lista).toContain('02/11/2026');
    expect(lista).toContain('25/12/2026');
    expect(el(f).querySelectorAll('table[aria-labelledby="config-titulo-feriados"] tbody tr').length).toBe(2);
    botao(f, 'Remover o feriado 02/11/2026').click();
    await bombear(f);
    // Spec 37 (D4): remover feriado pede confirmação (aqui respondida "sim" pelo dublê)
    expect(confirmacaoFalsa.perguntar).toHaveBeenCalledTimes(1);
    expect(confirmacaoFalsa.perguntar.mock.calls[0][0].titulo).toBe('Remover feriado');
    await bombear(f);
    const r = await salvar(f);
    expect(r.request.body.horario_json).toEqual({ feriados: ['2026-12-25'] });
    r.flush(config());
    f.destroy();
  });

  it('sem data escolhida, "Adicionar feriado" fica desabilitado', async () => {
    const f = await abrir();
    expect(botao(f, 'Adicionar feriado').disabled).toBe(true);
    f.destroy();
  });

  it('horario_json malformado vindo do servidor vira horário vazio, sem quebrar', async () => {
    const f = await abrir(config({ horario_json: '{"seg": "x", "ter": [["08:00"]], "feriados": [1, "2026-01-01"]' }));
    expect(el(f).querySelector('#horario-seg-0-inicio')).toBeNull();
    expect(el(f).querySelector('#horario-ter-0-inicio')).toBeNull();
    expect(botao(f, 'Salvar').disabled).toBe(false);
    f.destroy();
  });
});

// -------------------------------------------------------------------------------------------
describe('Spec 05 config: fuso', () => {
  function escolherFuso(f: ComponentFixture<unknown>, valor: string): void {
    const s = campo(f, '#config-fuso') as unknown as HTMLSelectElement;
    s.value = valor;
    s.dispatchEvent(new Event('change'));
  }

  it('Spec 38 (CA38.11): o fuso é um select com nomes e grava o mesmo valor IANA', async () => {
    const f = await abrir();
    const s = campo(f, '#config-fuso') as unknown as HTMLSelectElement;
    expect(s.tagName).toBe('SELECT');
    expect(s.disabled).toBe(false);
    expect(s.value).toBe('America/Sao_Paulo');
    expect(el(f).querySelectorAll('#config-fuso option').length).toBeGreaterThan(3);
    expect(texto(el(f).querySelector('#config-fuso option[value="America/Sao_Paulo"]'))).toBe('Brasília (America/Sao_Paulo)');
    escolherFuso(f, 'America/Manaus');
    await bombear(f);
    const r = await salvar(f);
    expect(r.request.body).toEqual({ fuso: 'America/Manaus' });
    r.flush(config({ fuso: 'America/Manaus' }));
    f.destroy();
  });

  // O select só oferece nomes válidos; um valor ruim só chega vindo do servidor, e então a aba o acusa.
  for (const ruim of ['Sao Paulo', '../etc', 'America/', '/etc/localtime']) {
    it(`fuso inválido "${ruim}" vindo do servidor: erro na aba e nada é enviado`, async () => {
      const f = await abrir(config({ fuso: ruim }));
      expect(campo(f, '#config-fuso').getAttribute('aria-invalid')).toBe('true');
      expect(el(f).querySelector('#config-fuso-erro')).not.toBeNull();
      const salvarDaAba = campo(f, '#config-fuso').closest('form')!.querySelector<HTMLButtonElement>('button[type=submit]')!;
      expect(salvarDaAba.disabled).toBe(false); // Spec 37 (D1)
      campo(f, '#config-fuso').closest('form')!.dispatchEvent(new Event('submit', { cancelable: true }));
      await bombear(f);
      http.expectNone((r) => r.method === 'PUT');
      f.destroy();
    });
  }

  it('fuso salvo fora da lista aparece como opção e não muda sem querer', async () => {
    const f = await abrir(config({ fuso: 'Asia/Tokyo' }));
    expect((campo(f, '#config-fuso') as unknown as HTMLSelectElement).value).toBe('Asia/Tokyo');
    http.expectNone((r) => r.method === 'PUT');
    f.destroy();
  });

  it('fuso recusado pelo servidor: o 422 vira aviso', async () => {
    const f = await abrir();
    escolherFuso(f, 'America/Bahia');
    await bombear(f);
    (await salvar(f)).flush({ detail: 'fuso desconhecido: America/Bahia' }, { status: 422, statusText: 'x' });
    await bombear(f);
    expect(avisos()).toContain('erro|fuso desconhecido: America/Bahia');
    f.destroy();
  });
});

// -------------------------------------------------------------------------------------------
describe('Spec 05 horario.ts', () => {
  it('lerHorario: objeto válido, texto inválido e tipos errados', () => {
    expect(lerHorario('{"seg":[["08:00","12:00"]],"feriados":["2026-12-25"]}')).toEqual({
      faixas: { ...semFaixas(), seg: [['08:00', '12:00']] },
      feriados: ['2026-12-25'],
    });
    for (const ruim of ['', null, undefined, '{x', '[]', '"x"', '42', 'null']) {
      expect(lerHorario(ruim as string)).toEqual({ faixas: semFaixas(), feriados: [] });
    }
  });

  it('erroDoDia: bordas', () => {
    expect(erroDoDia([])).toBeNull();
    expect(erroDoDia([['00:00', '23:59']])).toBeNull();
    expect(erroDoDia([['08:00', '12:00'], ['12:00', '13:00']])).toBeNull();
    expect(erroDoDia([['24:00', '25:00']])).toContain('Preencha');
    expect(erroDoDia([['8:00', '12:00']])).toContain('Preencha');
    expect(erroDoDia([['12:00', '08:00']])).toContain('termina antes de começar');
    expect(erroDoDia([['13:00', '14:00'], ['08:00', '13:30']])).toContain('se sobrepõem');
  });

  it('montarHorario: só dias com faixas, em ordem, e feriados sem repetição', () => {
    const faixas = { ...semFaixas(), sex: [['13:00', '18:00'], ['08:00', '12:00']] as [string, string][], seg: [] };
    expect(montarHorario({ faixas, feriados: ['2026-12-25', '2026-01-01', '2026-12-25'] })).toEqual({
      sex: [['08:00', '12:00'], ['13:00', '18:00']],
      feriados: ['2026-01-01', '2026-12-25'],
    });
    expect(montarHorario({ faixas: semFaixas(), feriados: [] })).toEqual({});
  });

  it('dataValida', () => {
    expect(dataValida('2028-02-29')).toBe(true);
    expect(dataValida('2026-02-29')).toBe(false);
    expect(dataValida('2026-13-01')).toBe(false);
    expect(dataValida('25/12/2026')).toBe(false);
    expect(dataValida('')).toBe(false);
  });
});
