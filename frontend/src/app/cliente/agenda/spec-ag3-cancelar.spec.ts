// Spec AG3, CAG3.11 no front: "Avisar o contato pelo WhatsApp" marcada por padrão com conversa, desabilitada sem conversa (com o motivo), ausente sem
// atendimento_envio editar; o desfecho do aviso aparece e o cancelamento vale mesmo se o aviso falhar.
import { BASE, Tela, abrirAgenda, calendario, clicar, comp, dialogo, estabilizar, limparJanelas, pedido, simularDialogo, texto } from '../../test/ag3';

let restaurar: () => void;
beforeEach(() => (restaurar = simularDialogo()));
afterEach(() => {
  limparJanelas();
  restaurar();
});

const COM_CONVERSA = comp({ contato: { nome: 'Ana', telefone: null, conversa_id: 7 }, observacao: 'nota interna' });

async function abrirCancelar(t: Tela): Promise<HTMLElement> {
  await clicar(t, '[data-compromisso="1"]', t.el);
  await clicar(t, '[data-acao="cancelar"]', dialogo()!);
  return dialogo()!;
}

describe('Agenda: cancelar (CAG3.11)', () => {
  it('com conversa: a caixa vem marcada, mostra o texto padrão (sem a observação) e manda avisar_contato verdadeiro', async () => {
    const t = await abrirAgenda({ compromissos: [COM_CONVERSA] });
    const d = await abrirCancelar(t);
    const caixa = d.querySelector('[data-avisar]') as HTMLInputElement;
    expect(caixa.checked).toBe(true);
    expect(caixa.disabled).toBe(false);
    const previa = texto(d.querySelector('[data-texto-do-aviso]'));
    expect(previa).toContain('Olá, Ana! Seu horário de Limpeza de pele (quinta, 10/12, às 15:00) foi cancelado. Se quiser marcar outro, é só responder aqui.');
    expect(previa).not.toContain('nota interna');
    await clicar(t, '[data-confirmar-cancelamento]', d);
    const post = pedido(t.http, 'POST', '/compromissos/1/cancelar');
    expect(post.request.body).toEqual({ avisar_contato: true });
    post.flush({ compromisso: comp({ situacao: 'cancelado', acoes: [] }), aviso: 'enviado' });
    await estabilizar(t.fixture, 4);
    expect(dialogo()).toBeNull();
    expect(texto(t.el.querySelector('[data-aviso-da-acao]'))).toBe('Horário cancelado. O contato foi avisado pelo WhatsApp.');
  });

  it('desmarcar a caixa cancela sem avisar', async () => {
    const t = await abrirAgenda({ compromissos: [COM_CONVERSA] });
    const d = await abrirCancelar(t);
    await clicar(t, '[data-avisar]', d);
    expect(d.querySelector('[data-texto-do-aviso]')).toBeNull();
    await clicar(t, '[data-confirmar-cancelamento]', d);
    const post = pedido(t.http, 'POST', '/compromissos/1/cancelar');
    expect(post.request.body).toEqual({ avisar_contato: false });
    post.flush({ compromisso: comp({ situacao: 'cancelado', acoes: [] }), aviso: null });
    await estabilizar(t.fixture, 4);
    expect(texto(t.el.querySelector('[data-aviso-da-acao]'))).toBe('Horário cancelado.');
  });

  it('sem conversa: a caixa fica desabilitada, desmarcada, com "Sem conversa no WhatsApp: avise por telefone."', async () => {
    const t = await abrirAgenda({ compromissos: [comp()] });
    const d = await abrirCancelar(t);
    const caixa = d.querySelector('[data-avisar]') as HTMLInputElement;
    expect(caixa.disabled).toBe(true);
    expect(caixa.checked).toBe(false);
    expect(texto(d.querySelector('[data-sem-conversa]'))).toBe('Sem conversa no WhatsApp: avise por telefone.');
    await clicar(t, '[data-confirmar-cancelamento]', d);
    expect(pedido(t.http, 'POST', '/compromissos/1/cancelar').request.body).toEqual({ avisar_contato: false });
  });

  it('sem atendimento_envio editar a caixa não aparece e o pedido nunca leva avisar_contato verdadeiro', async () => {
    const t = await abrirAgenda({ compromissos: [COM_CONVERSA], calendario: calendario({ pode_avisar_contato: false }) });
    const d = await abrirCancelar(t);
    expect(d.querySelector('[data-avisar]')).toBeNull();
    await clicar(t, '[data-confirmar-cancelamento]', d);
    expect(pedido(t.http, 'POST', '/compromissos/1/cancelar').request.body).toEqual({ avisar_contato: false });
  });

  it('aviso que falhou ou ficou incerto: o horário está cancelado e a tela diz o desfecho', async () => {
    for (const [aviso, frase] of [
      ['falhou', 'Horário cancelado, mas o aviso ao contato não saiu. Avise por telefone.'],
      ['incerto', 'Horário cancelado. Não deu para confirmar se o aviso chegou ao contato: confira a conversa.'],
    ] as const) {
      const t = await abrirAgenda({ compromissos: [COM_CONVERSA] });
      const d = await abrirCancelar(t);
      await clicar(t, '[data-confirmar-cancelamento]', d);
      pedido(t.http, 'POST', '/compromissos/1/cancelar').flush({ compromisso: comp({ situacao: 'cancelado', acoes: [] }), aviso });
      await estabilizar(t.fixture, 4);
      expect(texto(t.el.querySelector('[data-aviso-da-acao]'))).toBe(frase);
      // relê o período: o horário some (ou aparece cancelado na Lista)
      expect(t.http.match((r) => r.url === `${BASE}/compromissos` && r.method === 'GET').length).toBe(1);
    }
  });

  it('erro do servidor (403, 409) fica no diálogo, que continua aberto', async () => {
    const t = await abrirAgenda({ compromissos: [COM_CONVERSA] });
    const d = await abrirCancelar(t);
    await clicar(t, '[data-confirmar-cancelamento]', d);
    pedido(t.http, 'POST', '/compromissos/1/cancelar').flush({ detail: 'Sem permissão para avisar o contato.' }, { status: 403, statusText: 'Forbidden' });
    await estabilizar(t.fixture, 3);
    expect(dialogo()).toBeTruthy();
    expect(texto(d.querySelector('[data-erro="geral"]'))).toBe('Sem permissão para avisar o contato.');
  });
});
