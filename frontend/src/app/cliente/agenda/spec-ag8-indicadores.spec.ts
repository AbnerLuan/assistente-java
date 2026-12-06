// Spec AG8 (CAG8.4) no front: a seção "Agenda" dos indicadores (destaque do pitch, quadros, ocupação, 404 e 403 escondem a seção) e o cartão "fora do horário" do Início (só com o item
// Indicadores no menu e a agenda ligada). API simulada; dados sintéticos.
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Component } from '@angular/core';
import { AgendaNoInicio } from './agenda-no-inicio';
import { IndicadoresDaAgenda } from './indicadores-da-agenda.service';
import { IndicadoresDaAgendaSecao, percentual } from './indicadores-da-agenda';
import { HojeNaAgenda } from './agenda.tipos';
import { PAINEL_AG3, BASE, estabilizar, preparar, texto } from '../../test/ag3';
import { IndicadoresDoClientePage } from '../indicadores/indicadores-do-cliente.page';

const INDICADORES = '/api/cliente/indicadores/agenda';

const DADOS: IndicadoresDaAgenda = {
  periodo: { desde: '2026-12-07', ate: '2026-12-13', dias: 7 },
  marcados: { ia: 3, painel: 1, grupo: 0, total: 4 },
  fora_do_horario: { total: 2, percentual: 66.7, feriado: 0, fim_de_semana: 1, noite: 1 },
  remarcados: { ia: 0, painel: 0, grupo: 0, total: 0 },
  cancelados: { ia: 0, painel: 1, grupo: 0, total: 1 },
  expirados: 0,
  confirmacao: { pedidas: 4, confirmadas: 3, taxa: 75 },
  faltas: { atendidos: 5, faltas: 1, taxa: 16.7, sem_registro: 0 },
  recuperados_pela_espera: 2,
  ocupacao: [{ recurso_id: 1, nome: 'Carla', minutos_de_expediente: 2700, minutos_ocupados: 540, percentual: 20 }],
};

@Component({ selector: 'app-anfitriao-ag8', imports: [IndicadoresDaAgendaSecao], template: '<app-indicadores-da-agenda [desde]="desde" [ate]="ate" />' })
class Anfitriao {
  desde = '2026-12-07';
  ate = '2026-12-13';
}

async function abrirSecao(resposta: IndicadoresDaAgenda | { status: number }) {
  const { http } = preparar();
  const fixture: ComponentFixture<Anfitriao> = TestBed.createComponent(Anfitriao);
  fixture.detectChanges();
  await estabilizar(fixture, 2);
  const r = http.expectOne((x) => x.url === INDICADORES);
  expect(r.request.params.get('desde')).toBe('2026-12-07');
  expect(r.request.params.get('ate')).toBe('2026-12-13');
  if ('status' in resposta) r.flush({ detail: 'x' }, { status: resposta.status, statusText: 'erro' });
  else r.flush(resposta);
  await estabilizar(fixture, 3);
  return { el: fixture.nativeElement as HTMLElement, http };
}

describe('Indicadores da agenda (CAG8.4)', () => {
  it('mostra o destaque do pitch, os quadros e a ocupação por profissional', async () => {
    const t = await abrirSecao(DADOS);
    expect(texto(t.el.querySelector('[data-destaque-fora-do-horario]'))).toBe('A IA marcou 2 horários fora do horário de atendimento (66,7% das marcações da IA)');
    expect(texto(t.el.querySelector('[data-cartao="agenda-marcados"]'))).toContain('4');
    expect(texto(t.el.querySelector('[data-cartao="agenda-marcados"]'))).toContain('3 pela IA, 1 pelo painel, 0 pelo grupo');
    expect(texto(t.el.querySelector('[data-cartao="agenda-confirmacao"]'))).toContain('75%');
    expect(texto(t.el.querySelector('[data-cartao="agenda-faltas"]'))).toContain('16,7%');
    expect(texto(t.el.querySelector('[data-cartao="agenda-espera"]'))).toContain('2');
    const celulas = Array.from(t.el.querySelectorAll('[data-ocupacao] td')).map((c) => texto(c));
    expect(celulas).toEqual(['Carla', '20%']);
  });

  it('sem horário fora do expediente o destaque dá lugar à frase neutra', async () => {
    const t = await abrirSecao({ ...DADOS, fora_do_horario: { total: 0, percentual: null, feriado: 0, fim_de_semana: 0, noite: 0 } });
    expect(t.el.querySelector('[data-destaque-fora-do-horario]')).toBeNull();
    expect(t.el.querySelector('[data-sem-fora-do-horario]')).not.toBeNull();
  });

  it('404 (função desligada) e 403 (sem permissão) escondem a seção, sem erro na tela', async () => {
    for (const status of [404, 403]) {
      const t = await abrirSecao({ status });
      expect(t.el.querySelector('[data-bloco="agenda"]')).toBeNull();
      expect(t.el.querySelector('[role="alert"]')).toBeNull();
    }
  });

  it('percentual: o servidor entrega de 0 a 100 e a tela só formata; sem valor, nada', () => {
    expect(percentual(66.7)).toBe('66,7%');
    expect(percentual(100)).toBe('100%');
    expect(percentual(null)).toBeNull();
  });
});

describe('Agenda no Início: fora do horário (CAG8.4)', () => {
  const HOJE: HojeNaAgenda = { data: '2026-12-10', ativa: true, modo_ia: 'marca', total: 1, confirmados: 1, sem_confirmacao: 0, pendentes: { total: 0, itens: [] }, marcados_pela_ia_7_dias: 3 };

  async function abrir(menu: string[], ativa = true) {
    const { http } = preparar({ painel: { ...PAINEL_AG3, menu: menu as never } });
    const fixture = TestBed.createComponent(AgendaNoInicio);
    fixture.detectChanges();
    await estabilizar(fixture, 2);
    http.expectOne(`${BASE}/hoje`).flush({ ...HOJE, ativa });
    await estabilizar(fixture, 3);
    return { fixture, el: fixture.nativeElement as HTMLElement, http };
  }

  it('com o item Indicadores no menu mostra o cartão dos últimos 7 dias e o link', async () => {
    const t = await abrir(['inicio', 'agenda', 'indicadores']);
    const r = t.http.expectOne((x) => x.url === INDICADORES);
    expect(r.request.params.get('desde')).toBeTruthy();
    expect(r.request.params.get('ate')).toBeTruthy();
    r.flush(DADOS);
    await estabilizar(t.fixture, 3);
    expect(t.el.querySelector('[data-ver-indicadores-da-agenda]')?.getAttribute('href')).toBe('/cliente/indicadores');
    expect(texto(t.el.querySelector('[data-cartao="fora-do-horario"] [data-total]'))).toBe('2');
  });

  it('sem o item Indicadores, nenhum pedido; com a agenda desligada, também nenhum', async () => {
    const sem = await abrir(['inicio', 'agenda']);
    sem.http.expectNone((x) => x.url === INDICADORES);
    expect(sem.el.querySelector('[data-cartao="fora-do-horario"]')).toBeNull();
    const desligada = await abrir(['inicio', 'agenda', 'indicadores'], false);
    desligada.http.expectNone((x) => x.url === INDICADORES);
  });
});

describe('Indicadores do cliente: seção da agenda só com o item no menu (CAG8.4)', () => {
  const GERAIS = {
    periodo: { desde: '2026-12-07', ate: '2026-12-13', dias: 7 },
    numero_id: null,
    numeros: [],
    conversas_atendidas: 1,
    mapa_hora: Array.from({ length: 7 }, () => Array.from({ length: 24 }, () => 0)),
    por_dia: [],
    resolvidas_pela_ia: { ligada: true, conversas: 0, resolvidas: 0, taxa: null },
    transferencias: { total: 0, por_motivo: [] },
    espera_apos_transferencia: { mediana_s: null, amostras: 0 },
  };

  async function abrir(menu: string[]) {
    const { http } = preparar({ painel: { ...PAINEL_AG3, menu: menu as never } });
    const fixture = TestBed.createComponent(IndicadoresDoClientePage);
    fixture.detectChanges();
    await estabilizar(fixture, 2);
    http.expectOne((r) => r.url === '/api/cliente/indicadores').flush(GERAIS);
    http.match((r) => r.url === '/api/cliente/indicadores/por-atendente').forEach((r) => r.flush({ periodo: GERAIS.periodo, numero_id: null, atendentes: [] }));
    await estabilizar(fixture, 3);
    return http;
  }

  it('sem o item agenda no menu, /api/cliente/indicadores/agenda não é chamada', async () => {
    const http = await abrir(['inicio', 'indicadores']);
    http.expectNone((r) => r.url === INDICADORES);
  });

  it('com o item agenda no menu, a seção é pedida com o período da tela', async () => {
    const http = await abrir(['inicio', 'indicadores', 'agenda']);
    const r = http.expectOne((x) => x.url === INDICADORES);
    expect(r.request.params.get('desde')).toBe('2026-12-07');
    expect(r.request.params.get('ate')).toBe('2026-12-13');
  });
});
