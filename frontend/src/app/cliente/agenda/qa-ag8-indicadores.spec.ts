// QA da AG8 no front: seção de indicadores da agenda com números zerados, percentuais nulos, singular, nome de profissional hostil (HTML e unicode) e troca de período com resposta
// atrasada. API simulada; dados sintéticos.
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Component, signal } from '@angular/core';
import { IndicadoresDaAgenda } from './indicadores-da-agenda.service';
import { IndicadoresDaAgendaSecao, percentual } from './indicadores-da-agenda';
import { estabilizar, preparar, texto } from '../../test/ag3';

const INDICADORES = '/api/cliente/indicadores/agenda';

const VAZIO: IndicadoresDaAgenda = {
  periodo: { desde: '2026-01-05', ate: '2026-01-11', dias: 7 },
  marcados: { ia: 0, painel: 0, grupo: 0, total: 0 },
  fora_do_horario: { total: 0, percentual: null, feriado: 0, fim_de_semana: 0, noite: 0 },
  remarcados: { ia: 0, painel: 0, grupo: 0, total: 0 },
  cancelados: { ia: 0, painel: 0, grupo: 0, total: 0 },
  expirados: 0,
  confirmacao: { pedidas: 0, confirmadas: 0, taxa: null },
  faltas: { atendidos: 0, faltas: 0, taxa: null, sem_registro: 0 },
  recuperados_pela_espera: 0,
  ocupacao: [],
};

@Component({
  selector: 'app-anfitriao-qa-ag8',
  imports: [IndicadoresDaAgendaSecao],
  template: '<app-indicadores-da-agenda [desde]="desde()" [ate]="ate()" />',
})
class Anfitriao {
  desde = signal('2026-01-05');
  ate = signal('2026-01-11');
}

async function abrir(): Promise<{
  fixture: ComponentFixture<Anfitriao>;
  http: ReturnType<typeof preparar>['http'];
}> {
  const { http } = preparar();
  const fixture = TestBed.createComponent(Anfitriao);
  fixture.detectChanges();
  await estabilizar(fixture, 2);
  return { fixture, http };
}

describe('QA AG8: indicadores da agenda (CAG8.4)', () => {
  it('QA_AG8_zerado: tudo zero e percentuais nulos mostram traço e a frase neutra, sem NaN nem Infinity', async () => {
    const { fixture, http } = await abrir();
    http.expectOne((x) => x.url === INDICADORES).flush(VAZIO);
    await estabilizar(fixture, 3);
    const el = fixture.nativeElement as HTMLElement;
    const tudo = texto(el);
    expect(tudo).not.toContain('NaN');
    expect(tudo).not.toContain('Infinity');
    expect(tudo).not.toContain('undefined');
    expect(tudo).not.toContain('null');
    expect(el.querySelector('[data-destaque-fora-do-horario]')).toBeNull();
    expect(texto(el.querySelector('[data-cartao="agenda-confirmacao"]'))).toContain('—');
    expect(texto(el.querySelector('[data-cartao="agenda-faltas"]'))).toContain('—');
  });

  it('QA_AG8_singular: um horário fora do expediente fala no singular', async () => {
    const { fixture, http } = await abrir();
    http
      .expectOne((x) => x.url === INDICADORES)
      .flush({
        ...VAZIO,
        marcados: { ia: 1, painel: 0, grupo: 0, total: 1 },
        fora_do_horario: { total: 1, percentual: 100, feriado: 0, fim_de_semana: 0, noite: 1 },
      });
    await estabilizar(fixture, 3);
    expect(
      texto(
        (fixture.nativeElement as HTMLElement).querySelector('[data-destaque-fora-do-horario]'),
      ),
    ).toBe('A IA marcou 1 horário fora do horário de atendimento (100% das marcações da IA)');
  });

  it('QA_AG8_nome_hostil: nome de profissional com HTML e unicode aparece como texto, nunca vira elemento', async () => {
    const { fixture, http } = await abrir();
    const nome = '<img src=x onerror=alert(1)> Zoë 日本 😀 =1+1';
    http
      .expectOne((x) => x.url === INDICADORES)
      .flush({
        ...VAZIO,
        ocupacao: [
          { recurso_id: 1, nome, minutos_de_expediente: 0, minutos_ocupados: 60, percentual: null },
        ],
      });
    await estabilizar(fixture, 3);
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('img')).toBeNull();
    const celulas = Array.from(el.querySelectorAll('[data-ocupacao] td')).map((c) => texto(c));
    expect(celulas).toEqual([nome, '—']);
  });

  it('QA_AG8_periodo_trocado: a resposta atrasada do período antigo não sobrescreve a do novo', async () => {
    const { fixture, http } = await abrir();
    const antigo = http.expectOne((x) => x.url === INDICADORES);
    fixture.componentInstance.desde.set('2026-02-02');
    fixture.componentInstance.ate.set('2026-02-08');
    fixture.detectChanges();
    await estabilizar(fixture, 2);
    const novo = http.expectOne(
      (x) => x.url === INDICADORES && x.params.get('desde') === '2026-02-02',
    );
    novo.flush({ ...VAZIO, marcados: { ia: 7, painel: 0, grupo: 0, total: 7 } });
    await estabilizar(fixture, 3);
    antigo.flush({ ...VAZIO, marcados: { ia: 1, painel: 0, grupo: 0, total: 1 } });
    await estabilizar(fixture, 3);
    expect(
      texto(
        (fixture.nativeElement as HTMLElement).querySelector('[data-cartao="agenda-marcados"]'),
      ),
    ).toContain('7');
  });

  it('QA_AG8_erro_500_e_rede_caida: a seção some em silêncio', async () => {
    for (const status of [500, 0]) {
      const { fixture, http } = await abrir();
      http.expectOne((x) => x.url === INDICADORES).flush('x', { status, statusText: 'erro' });
      await estabilizar(fixture, 3);
      const el = fixture.nativeElement as HTMLElement;
      expect(el.querySelector('[data-bloco="agenda"]')).toBeNull();
      expect(el.querySelector('[role="alert"]')).toBeNull();
    }
  });

  it('QA_AG8_percentual: bordas 0, 0,05 e valores fora de faixa não quebram a formatação', () => {
    expect(percentual(0)).toBe('0%');
    expect(percentual(0.05)).not.toContain('NaN');
    expect(percentual(Number.NaN as unknown as number) ?? '—').not.toContain('NaN');
  });
});
