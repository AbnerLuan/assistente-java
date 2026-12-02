// Spec AG5, CAG5.10 no front: o relatório Agenda › Faltas (período, resumo, por serviço, "sem registro" à parte) e o contador "N faltas nos últimos 12 meses" no cartão do compromisso.
import { TestBed } from '@angular/core/testing';
import { FaltasDaAgendaPage, percentual } from './faltas.page';
import { RelatorioDeFaltas, textoDasFaltas } from './agenda.tipos';
import { BASE, Tela, abrirAgenda, calendario, clicar, comp, dialogo, estabilizar, limparJanelas, preparar, simularDialogo, texto } from '../../test/ag3';

const RELATORIO: RelatorioDeFaltas = {
  de: '2026-10-01',
  ate: '2026-10-15',
  total: 7,
  atendidos: 3,
  faltas: 3,
  sem_registro: 1,
  taxa: 50,
  por_servico: [
    { servico_id: 10, nome: 'Limpeza de pele', total: 6, atendidos: 3, faltas: 2, sem_registro: 1, taxa: 40 },
    { servico_id: null, nome: 'Sem serviço', total: 1, atendidos: 0, faltas: 1, sem_registro: 0, taxa: 100 },
  ],
};

let restaurar: () => void;
beforeEach(() => (restaurar = simularDialogo()));
afterEach(() => {
  limparJanelas();
  restaurar();
});

describe('Agenda: faltas (CAG5.10)', () => {
  it('o texto do contador: nada com zero, singular e plural', () => {
    expect(textoDasFaltas(0)).toBeNull();
    expect(textoDasFaltas(undefined)).toBeNull();
    expect(textoDasFaltas(1)).toBe('1 falta nos últimos 12 meses');
    expect(textoDasFaltas(2)).toBe('2 faltas nos últimos 12 meses');
    expect(percentual(12.5)).toBe('12,5%');
  });

  it('o relatório mostra total, faltas, taxa, o sem registro à parte e a tabela por serviço', async () => {
    const { http } = preparar();
    const fixture = TestBed.createComponent(FaltasDaAgendaPage);
    fixture.detectChanges();
    const req = http.expectOne((r) => r.url === `${BASE}/faltas`);
    expect(req.request.params.get('de')).toBeTruthy();
    expect(req.request.params.get('ate')).toBeTruthy();
    req.flush(RELATORIO);
    await estabilizar(fixture, 3);
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('[data-total]')!.textContent).toContain('7');
    expect(el.querySelector('[data-faltas]')!.textContent).toContain('3');
    expect(el.querySelector('[data-taxa]')!.textContent).toContain('50,0%');
    expect(el.querySelector('[data-sem-registro]')!.textContent).toContain('1');
    const linhas = Array.from(el.querySelectorAll('[data-servico-linha]')).map((l) => texto(l as HTMLElement));
    expect(linhas).toHaveLength(2);
    expect(linhas[0]).toContain('Limpeza de pele');
    expect(linhas[0]).toContain('40,0%');
    expect(linhas[1]).toContain('Sem serviço');
  });

  it('sem atendido nem falta no período a taxa aparece como "—", não 0,0%', async () => {
    const { http } = preparar();
    const fixture = TestBed.createComponent(FaltasDaAgendaPage);
    fixture.detectChanges();
    http.expectOne((r) => r.url === `${BASE}/faltas`).flush({
      ...RELATORIO,
      total: 2,
      atendidos: 0,
      faltas: 0,
      sem_registro: 2,
      taxa: 0,
      por_servico: [{ servico_id: 10, nome: 'Limpeza de pele', total: 2, atendidos: 0, faltas: 0, sem_registro: 2, taxa: 0 }],
    });
    await estabilizar(fixture, 3);
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('[data-taxa]')!.textContent).toContain('—');
    expect(el.querySelector('[data-taxa]')!.textContent).not.toContain('0,0%');
    expect(texto(el.querySelector('[data-servico-linha]') as HTMLElement)).not.toContain('0,0%');
  });

  it('escolher 7 dias pede de novo com o período de 7 dias', async () => {
    const { http } = preparar();
    const fixture = TestBed.createComponent(FaltasDaAgendaPage);
    fixture.detectChanges();
    http.expectOne((r) => r.url === `${BASE}/faltas`).flush(RELATORIO);
    await estabilizar(fixture, 3);
    (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>('[data-periodo="7"]')!.click();
    await estabilizar(fixture, 2);
    const req = http.expectOne((r) => r.url === `${BASE}/faltas`);
    const dias = (Date.parse(req.request.params.get('ate')!) - Date.parse(req.request.params.get('de')!)) / 86_400_000;
    expect(dias).toBe(6);
    req.flush({ ...RELATORIO, total: 0, por_servico: [] });
    await estabilizar(fixture, 3);
    expect((fixture.nativeElement as HTMLElement).querySelector('[data-vazio]')).toBeTruthy();
  });

  it('o 404 (agenda desligada) mostra a página não encontrada', async () => {
    const { http } = preparar();
    const fixture = TestBed.createComponent(FaltasDaAgendaPage);
    fixture.detectChanges();
    http.expectOne((r) => r.url === `${BASE}/faltas`).flush({ detail: 'Not Found' }, { status: 404, statusText: 'erro' });
    await estabilizar(fixture, 3);
    expect((fixture.nativeElement as HTMLElement).querySelector('[data-periodos]')).toBeNull();
  });

  it('o detalhe do compromisso mostra "2 faltas nos últimos 12 meses" e some com zero', async () => {
    const t: Tela = await abrirAgenda({
      calendario: calendario(),
      compromissos: [
        comp({ id: 1, contato: { nome: 'Ana', telefone: null, conversa_id: 5, faltas_12_meses: 2 } }),
        comp({ id: 2, hora_local: '17:00', hora_fim_local: '18:00', inicio: '2026-12-10T17:00:00-04:00', fim: '2026-12-10T18:00:00-04:00', contato: { nome: 'Bia', telefone: null, conversa_id: null, faltas_12_meses: 0 } }),
      ],
    });
    await clicar(t, '[data-compromisso="1"]', t.el);
    expect(dialogo()!.querySelector('[data-faltas]')!.textContent).toContain('2 faltas nos últimos 12 meses');
    limparJanelas();
    await clicar(t, '[data-compromisso="2"]', t.el);
    expect(dialogo()!.querySelector('[data-faltas]')).toBeNull();
  });
});
