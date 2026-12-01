// Spec 38, CA38.11 (texto do botão emendado pelo U5, lote 7, CAU5.20.5): na aba Horário, "Copiar para os dias úteis" e "Preencher: seg a sex, 8h às 18h" preenchem as faixas, e o
// fuso é um select que grava o mesmo valor IANA de antes; "Agora: aberto/fechado" vem do resumo. API simulada.
import { HttpTestingController } from '@angular/common/http/testing';
import { RouterTestingHarness } from '@angular/router/testing';
import { ConfigAtendimento } from '../../core/api';
import { FUSOS } from './aba-horario';
import { abrirPagina, bombear, cfg, configurarPagina, num, q, qa, resumo, texto } from '../../test/pagina-numero';

let http: HttpTestingController;

beforeEach(() => {
  ({ http } = configurarPagina());
});

afterEach(() => localStorage.clear());

async function horario(config: Partial<ConfigAtendimento> = {}, horarioAgora: 'dentro' | 'fora' | 'sem_horario' = 'dentro') {
  return abrirPagina(http, '/numeros/5/horario', {
    numeros: [num(5, 'Loja Centro')],
    configs: { 5: cfg({ numero_id: 5, ...config }) },
    resumos: [resumo(5, { horario: horarioAgora })],
  });
}

const faixasDe = (h: RouterTestingHarness, dia: string): string[][] =>
  qa<HTMLInputElement>(h, `input[id^="horario-${dia}-"][id$="-inicio"]`).map((ini, i) => [
    ini.value,
    q<HTMLInputElement>(h, `#horario-${dia}-${i}-fim`)!.value,
  ]);

const botao = (h: RouterTestingHarness, rotulo: string) =>
  qa<HTMLButtonElement>(h, 'button').find((b) => texto(b) === rotulo || b.getAttribute('aria-label') === rotulo)!;

function digitarHora(h: RouterTestingHarness, id: string, valor: string): void {
  const i = q<HTMLInputElement>(h, `#${id}`)!;
  i.value = valor;
  i.dispatchEvent(new Event('input'));
}

async function salvar(h: RouterTestingHarness) {
  q<HTMLFormElement>(h, '#aba-horario-form')!.dispatchEvent(new Event('submit', { cancelable: true }));
  await bombear(h);
  return http.expectOne((r) => r.method === 'PUT');
}

const DIAS_UTEIS = ['seg', 'ter', 'qua', 'qui', 'sex'];

describe('CA38.11 atalhos de horário', () => {
  it('CA38.11 "Preencher: seg a sex, 8h às 18h" preenche de segunda a sexta e deixa sábado, domingo e feriados como estavam', async () => {
    const h = await horario({
      horario_json: JSON.stringify({ sab: [['09:00', '12:00']], feriados: ['2026-12-25'] }),
    });
    botao(h, 'Preencher: seg a sex, 8h às 18h').click();
    await bombear(h);
    for (const d of DIAS_UTEIS) expect(faixasDe(h, d), d).toEqual([['08:00', '18:00']]);
    expect(faixasDe(h, 'sab')).toEqual([['09:00', '12:00']]);
    expect(faixasDe(h, 'dom')).toEqual([]);
    const p = await salvar(h);
    expect(p.request.body.horario_json).toEqual({
      seg: [['08:00', '18:00']],
      ter: [['08:00', '18:00']],
      qua: [['08:00', '18:00']],
      qui: [['08:00', '18:00']],
      sex: [['08:00', '18:00']],
      sab: [['09:00', '12:00']],
      feriados: ['2026-12-25'],
    });
    p.flush(cfg({ numero_id: 5 }));
  });

  it('CA38.11 o atalho substitui faixas existentes dos dias úteis (não soma)', async () => {
    const h = await horario({ horario_json: JSON.stringify({ ter: [['07:00', '11:00'], ['13:00', '16:00']] }) });
    botao(h, 'Preencher: seg a sex, 8h às 18h').click();
    await bombear(h);
    expect(faixasDe(h, 'ter')).toEqual([['08:00', '18:00']]);
  });

  it('CA38.11 o atalho sozinho conta como alteração (tag de alterações não salvas)', async () => {
    const h = await horario({ horario_json: '{}' });
    botao(h, 'Preencher: seg a sex, 8h às 18h').click();
    await bombear(h);
    expect(q(h, '[data-alteracoes-pendentes]')).not.toBeNull();
  });

  it('CA38.11 o atalho num horário que já é esse não gera alteração', async () => {
    const igual = JSON.stringify(Object.fromEntries(DIAS_UTEIS.map((d) => [d, [['08:00', '18:00']]])));
    const h = await horario({ horario_json: igual });
    botao(h, 'Preencher: seg a sex, 8h às 18h').click();
    await bombear(h);
    expect(q(h, '[data-alteracoes-pendentes]')).toBeNull();
  });

  it('CA38.11 "Copiar para os dias úteis" copia as faixas da segunda para terça a sexta, sem mexer em fim de semana', async () => {
    const h = await horario({
      horario_json: JSON.stringify({ seg: [['08:00', '12:00'], ['13:30', '17:30']], qua: [['10:00', '11:00']], dom: [['09:00', '10:00']] }),
    });
    botao(h, 'Copiar para os dias úteis').click();
    await bombear(h);
    for (const d of DIAS_UTEIS) expect(faixasDe(h, d), d).toEqual([['08:00', '12:00'], ['13:30', '17:30']]);
    expect(faixasDe(h, 'dom')).toEqual([['09:00', '10:00']]);
    expect(faixasDe(h, 'sab')).toEqual([]);
  });

  it('CA38.11 a cópia é independente: mexer na terça depois não muda a segunda', async () => {
    const h = await horario({ horario_json: JSON.stringify({ seg: [['08:00', '12:00']] }) });
    botao(h, 'Copiar para os dias úteis').click();
    await bombear(h);
    digitarHora(h, 'horario-ter-0-fim', '15:00');
    await bombear(h);
    expect(faixasDe(h, 'seg')).toEqual([['08:00', '12:00']]);
    expect(faixasDe(h, 'ter')).toEqual([['08:00', '15:00']]);
  });

  it('CA38.11 o botão "Copiar" só existe quando a segunda tem faixa', async () => {
    const h = await horario({ horario_json: '{}' });
    expect(q(h, '[data-copiar-uteis]')).toBeNull();
    botao(h, 'Adicionar faixa em Segunda').click();
    await bombear(h);
    expect(q(h, '[data-copiar-uteis]')).not.toBeNull();
    botao(h, 'Remover a faixa 1 de Segunda').click();
    await bombear(h);
    expect(q(h, '[data-copiar-uteis]')).toBeNull();
  });

  it('CA38.11 copiar uma faixa incompleta da segunda leva o erro junto e o Salvar não envia', async () => {
    const h = await horario({ horario_json: JSON.stringify({ seg: [['08:00', '12:00']] }) });
    botao(h, 'Adicionar faixa em Segunda').click(); // segunda faixa vazia
    await bombear(h);
    botao(h, 'Copiar para os dias úteis').click();
    await bombear(h);
    expect(q(h, '#horario-ter-erro')).not.toBeNull();
    q<HTMLFormElement>(h, '#aba-horario-form')!.dispatchEvent(new Event('submit', { cancelable: true }));
    await bombear(h);
    http.expectNone((r) => r.method === 'PUT');
  });

  it('CA38.11 faixas sobrepostas e fim antes do início continuam recusadas', async () => {
    const h = await horario({ horario_json: JSON.stringify({ seg: [['08:00', '12:00']] }) });
    digitarHora(h, 'horario-seg-0-fim', '07:00');
    await bombear(h);
    expect(texto(q(h, '#horario-seg-erro'))).toContain('termina antes de começar');
    digitarHora(h, 'horario-seg-0-fim', '12:00');
    botao(h, 'Adicionar faixa em Segunda').click();
    await bombear(h);
    digitarHora(h, 'horario-seg-1-inicio', '11:00');
    digitarHora(h, 'horario-seg-1-fim', '13:00');
    await bombear(h);
    expect(texto(q(h, '#horario-seg-erro'))).toContain('se sobrepõem');
  });

  it('CA38.11 só leitura: nenhum atalho', async () => {
    const { EuService } = await import('../../core/eu.service');
    const { TestBed } = await import('@angular/core/testing');
    const { usuario } = await import('../../test/pagina-numero');
    TestBed.inject(EuService).eu.set(usuario({ numeros: 'ver', atendimento_conversas: 'ver', atendimento_config: 'ver' }));
    const h = await horario({ horario_json: JSON.stringify({ seg: [['08:00', '12:00']] }) });
    expect(q(h, '[data-preset]')).toBeNull();
    expect(q(h, '[data-copiar-uteis]')).toBeNull();
  });
});

describe('CA38.11 fuso em select', () => {
  it('CA38.11 o fuso é um select com nomes legíveis e o valor IANA', async () => {
    const h = await horario();
    const s = q<HTMLSelectElement>(h, '#config-fuso')!;
    expect(s.tagName).toBe('SELECT');
    expect(Array.from(s.options).map((o) => o.value)).toEqual(FUSOS.map((f) => f.valor));
    expect(texto(s.querySelector('option[value="America/Sao_Paulo"]'))).toBe('Brasília (America/Sao_Paulo)');
    expect(s.value).toBe('America/Sao_Paulo');
  });

  it('CA38.11 todo fuso da lista é um nome IANA aceito pelo servidor (regra de formato e existência)', () => {
    for (const f of FUSOS) {
      expect(f.valor, f.valor).toMatch(/^[A-Za-z0-9_+-]+(\/[A-Za-z0-9_+-]+)*$/);
      expect(() => new Intl.DateTimeFormat('pt-BR', { timeZone: f.valor }), f.valor).not.toThrow();
      expect(f.rotulo, f.valor).toContain(f.valor);
    }
    expect(new Set(FUSOS.map((f) => f.valor)).size).toBe(FUSOS.length);
  });

  it('CA38.11 escolher outro fuso grava exatamente o valor IANA (sem o nome bonito)', async () => {
    const h = await horario();
    const s = q<HTMLSelectElement>(h, '#config-fuso')!;
    s.value = 'America/Rio_Branco';
    s.dispatchEvent(new Event('change'));
    await bombear(h);
    const p = await salvar(h);
    expect(p.request.body).toEqual({ fuso: 'America/Rio_Branco' });
    p.flush(cfg({ numero_id: 5, fuso: 'America/Rio_Branco' }));
  });

  it('CA38.11 fuso salvo que não está na lista (ex.: UTC) aparece como opção e não é trocado sem querer', async () => {
    const h = await horario({ fuso: 'UTC' });
    const s = q<HTMLSelectElement>(h, '#config-fuso')!;
    expect(s.value).toBe('UTC');
    expect(Array.from(s.options).map((o) => o.value)).toContain('UTC');
    expect(q(h, '[data-alteracoes-pendentes]')).toBeNull();
    // Salvar outra coisa não manda o fuso
    botao(h, 'Preencher: seg a sex, 8h às 18h').click();
    await bombear(h);
    const p = await salvar(h);
    expect(Object.keys(p.request.body)).toEqual(['horario_json']);
    p.flush(cfg({ numero_id: 5, fuso: 'UTC' }));
  });

  it('CA38.11 um fuso salvo inválido é acusado e nada é enviado', async () => {
    const h = await horario({ fuso: '../etc' });
    expect(q(h, '#config-fuso-erro')).not.toBeNull();
    q<HTMLFormElement>(h, '#aba-horario-form')!.dispatchEvent(new Event('submit', { cancelable: true }));
    await bombear(h);
    http.expectNone((r) => r.method === 'PUT');
  });

  it('CA38.11 servidor recusa o fuso (422): aviso com o motivo', async () => {
    const h = await horario();
    const s = q<HTMLSelectElement>(h, '#config-fuso')!;
    s.value = 'America/Bahia';
    s.dispatchEvent(new Event('change'));
    await bombear(h);
    const p = await salvar(h);
    p.flush({ detail: 'fuso desconhecido: America/Bahia' }, { status: 422, statusText: 'x' });
    await bombear(h);
    const { TestBed } = await import('@angular/core/testing');
    const { Avisos } = await import('../../shared/avisos');
    expect(TestBed.inject(Avisos).lista().map((a) => a.mensagem)).toContain('fuso desconhecido: America/Bahia');
  });
});

describe('CA38.11 "Agora: aberto/fechado"', () => {
  it('CA38.11 mostra aberto, fechado e sem horário conforme o resumo', async () => {
    for (const [estado, esperado] of [
      ['dentro', 'Agora: aberto'],
      ['fora', 'Agora: fechado'],
      ['sem_horario', 'Agora: sem horário cadastrado'],
    ] as const) {
      const { TestBed } = await import('@angular/core/testing');
      TestBed.resetTestingModule();
      ({ http } = configurarPagina());
      const h = await horario({}, estado);
      expect(texto(q(h, '[data-horario-agora]')), estado).toBe(esperado);
    }
  });

  it('CA38.11 sem o resumo a aba não afirma nada sobre "agora"', async () => {
    const h = await RouterTestingHarness.create();
    await h.navigateByUrl('/numeros/5/horario');
    await bombear(h);
    http.match((r) => r.url === '/api/numeros').forEach((r) => r.flush([num(5, 'Loja Centro')]));
    http.match((r) => r.url === '/api/atendimento/numeros/5/config').forEach((r) => r.flush(cfg({ numero_id: 5 })));
    http.match((r) => r.url === '/api/atendimento/numeros/resumo').forEach((r) => r.flush({ detail: 'x' }, { status: 500, statusText: 'x' }));
    await bombear(h);
    expect(q(h, '[data-horario-agora]')).toBeNull();
  });
});
