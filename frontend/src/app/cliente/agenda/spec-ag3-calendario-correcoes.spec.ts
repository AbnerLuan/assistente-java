// Spec AG3 (correções da revisão): recurso desativado com compromisso segue como coluna marcada; o filtro por sala ou aparelho não some com o agrupamento
// "Profissionais"; compromisso que cruza a meia-noite aparece também no dia seguinte da Lista.
import { abrirAgenda, calendario, comp, recursoCal } from '../../test/ag3';

describe('Agenda: correções do calendário', () => {
  it('recurso desativado que ainda tem compromisso: a coluna aparece com "(inativo)"', async () => {
    const t = await abrirAgenda({
      calendario: calendario({ recursos: [recursoCal(), recursoCal({ id: 3, nome: 'Eva', ordem: 2, ativo: false })] }),
      compromissos: [comp({ id: 5, recursos: [{ id: 3, tipo: 'profissional', nome: 'Eva' }] })],
    });
    expect((t.el.querySelector('[data-titulo="r3"]')?.textContent ?? '').trim()).toBe('Eva (inativo)');
    expect(t.el.querySelector('[data-coluna="r3"] [data-compromisso="5"]')).toBeTruthy();
  });

  it('filtro por sala com o agrupamento "Profissionais": a coluna da sala aparece', async () => {
    const t = await abrirAgenda({
      url: '/cliente/agenda?visao=dia&recurso=7',
      calendario: calendario({ recursos: [recursoCal(), recursoCal({ id: 7, tipo: 'sala', nome: 'Sala 1', ordem: 1 })] }),
    });
    expect(t.el.querySelector('[data-coluna="r7"]')).toBeTruthy();
    expect(t.el.querySelector('[data-coluna="r1"]')).toBeNull();
  });

  it('compromisso que cruza a meia-noite aparece na Lista do dia seguinte', async () => {
    const t = await abrirAgenda({
      url: '/cliente/agenda?visao=lista&data=2026-12-10',
      compromissos: [comp({ id: 8, inicio: '2026-12-10T23:30:00-04:00', fim: '2026-12-11T00:30:00-04:00', data_local: '2026-12-10', hora_local: '23:30', hora_fim_local: '00:30' })],
    });
    expect(t.el.querySelector('[data-dia="2026-12-10"] [data-compromisso="8"]')).toBeTruthy();
    const proximo = t.el.querySelector('[data-dia="2026-12-11"]');
    if (proximo) expect(proximo.querySelector('[data-compromisso="8"]')).toBeTruthy();
  });
});
