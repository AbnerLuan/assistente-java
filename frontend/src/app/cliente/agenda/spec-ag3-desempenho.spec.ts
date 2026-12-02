// Spec AG3, CAG3.6: um dia com 60 compromissos em 6 colunas (dados sintéticos, API simulada) renderiza a grade completa em menos de 1 s, medido do recebimento
// dos dados ao fim da renderização.
import { RecursoDoCalendario } from './agenda.tipos';
import { abrirAgenda, calendario, comp, estabilizar, recursoCal, servirPeriodo, HOJE } from '../../test/ag3';

describe('Agenda: desempenho da grade (CAG3.6)', () => {
  it('60 compromissos em 6 colunas: a grade completa renderiza em menos de 1 s', async () => {
    const recursos: RecursoDoCalendario[] = Array.from({ length: 6 }, (_, i) => recursoCal({ id: i + 1, nome: `Profissional ${i + 1}`, ordem: i }));
    const t = await abrirAgenda({ calendario: calendario({ recursos }), semPeriodo: true });
    const todos = Array.from({ length: 60 }, (_, i) => {
      const coluna = i % 6;
      const hora = 9 + Math.floor(i / 6) * 0.75;
      const ini = Math.floor(hora) * 60 + Math.round((hora % 1) * 60);
      const h = (m: number) => `${String(Math.floor(m / 60)).padStart(2, '0')}:${String(m % 60).padStart(2, '0')}`;
      return comp({
        id: i + 1,
        inicio: `${HOJE}T${h(ini)}:00-04:00`,
        fim: `${HOJE}T${h(ini + 30)}:00-04:00`,
        hora_local: h(ini),
        hora_fim_local: h(ini + 30),
        contato: { nome: `Contato ${i + 1}`, telefone: null, conversa_id: null },
        recursos: [{ id: coluna + 1, tipo: 'profissional', nome: `Profissional ${coluna + 1}` }],
      });
    });
    const antes = performance.now();
    // O recebimento dos dados e a renderização: detectChanges e whenStable
    await servirPeriodo(t, todos, []);
    t.fixture.detectChanges();
    await t.fixture.whenStable();
    await estabilizar(t.fixture, 1);
    const gasto = performance.now() - antes;
    expect(t.el.querySelectorAll('[data-coluna]').length).toBe(6);
    expect(t.el.querySelectorAll('[data-compromisso]').length).toBe(60);
    expect(gasto).toBeLessThan(1000);
  });
});
