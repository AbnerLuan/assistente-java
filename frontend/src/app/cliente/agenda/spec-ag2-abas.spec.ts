// Spec AG2, CAG2.10 no front: "Ligar a agenda" desabilitado com o motivo; desligar pelo topo pede confirmação; o aviso fixo do telefone aparece nas abas.
import { abrir, clicar, configuracao, configuracaoLigada, enviar, responder, servico, URL_CONFIG } from '../../test/ag2';

const MOTIVO = 'Para ligar a agenda, cadastre pelo menos um serviço e um horário.';
const URL_LIGAR = '/api/cliente/agenda/ligar';
const URL_DESLIGAR = '/api/cliente/agenda/desligar';

describe('Agenda: ligar e desligar (CAG2.10)', () => {
  it('sem serviço ativo, "Ligar a agenda" fica desabilitado com o motivo visível', async () => {
    const t = await abrir(configuracao({ servicos: [servico({ ativo: false })] }), { etapa: 'ia' });
    const ligar = t.el.querySelector('[data-ligar]') as HTMLButtonElement;
    expect(ligar.disabled).toBe(true);
    expect(t.el.querySelector('[data-motivo-ligar]')?.textContent).toContain(MOTIVO);
  });

  it('com serviço e horário, o botão liga; sem faixa no expediente, fica desabilitado com o motivo', async () => {
    const semHorario = configuracao({ servicos: [servico()] }, { expediente: { seg: [], ter: [] } as never });
    const t = await abrirNoUltimoPasso(semHorario);
    const ligar = t.el.querySelector('[data-ligar]') as HTMLButtonElement;
    expect(ligar.disabled).toBe(true);
    expect(t.el.querySelector('[data-motivo-ligar]')?.textContent).toContain(MOTIVO);
    expect(ligar.getAttribute('aria-describedby')).toBe('ag-motivo-ligar');
  });

  it('o ligar do servidor recusado (422) mostra o motivo e não passa às abas', async () => {
    const t = await abrirNoUltimoPasso(configuracao({ servicos: [servico()] }));
    const ligar = t.el.querySelector('[data-ligar]') as HTMLButtonElement;
    expect(ligar.disabled).toBe(false);
    await enviar(t);
    await responder(t, 'POST', URL_LIGAR, { detail: MOTIVO }, 422);
    expect(t.el.querySelector('[data-erro="gravar"]')?.textContent).toContain(MOTIVO);
    expect(t.el.querySelector('[data-abas]')).toBeNull();
  });

  it('desligar pelo topo pede confirmação com o texto certo e, confirmado, desliga sem reler a configuração', async () => {
    const t = await abrir(configuracaoLigada());
    const caixa = t.el.querySelector('[data-agenda-ligada]') as HTMLInputElement;
    caixa.checked = false;
    caixa.dispatchEvent(new Event('change', { bubbles: true }));
    await responder(t, 'POST', URL_DESLIGAR, { ativa: false, ligada_em: '2026-12-01T10:00:00-03:00' });
    expect(t.confirmacao.perguntas[0].mensagem).toBe('A IA deixa de marcar horários. Os compromissos ficam.');
    t.http.expectNone((r) => r.method === 'GET' && r.url === URL_CONFIG);
    expect((t.el.querySelector('[data-agenda-ligada]') as HTMLInputElement).checked).toBe(false);
    // os serviços continuam na tela
    expect(t.el.querySelectorAll('[data-servico]').length).toBe(2);
  });

  it('recusar a confirmação não chama o servidor e a chave volta a ligada', async () => {
    const t = await abrir(configuracaoLigada());
    t.confirmacao.resposta = false;
    const caixa = t.el.querySelector('[data-agenda-ligada]') as HTMLInputElement;
    caixa.checked = false;
    caixa.dispatchEvent(new Event('change', { bubbles: true }));
    await clicar(t, t.el.querySelector('h1')!);
    expect(caixa.checked).toBe(true);
    t.http.expectNone((r) => r.method !== 'GET');
  });

  it('ligar de novo pelo topo chama POST ligar; o 422 volta a chave e mostra o motivo', async () => {
    const t = await abrir(configuracaoLigada({}, { ativa: false }));
    const caixa = t.el.querySelector('[data-agenda-ligada]') as HTMLInputElement;
    caixa.checked = true;
    caixa.dispatchEvent(new Event('change', { bubbles: true }));
    await responder(t, 'POST', URL_LIGAR, { detail: MOTIVO }, 422);
    expect(t.el.querySelector('[data-erro="ligar"]')?.textContent).toContain(MOTIVO);
    expect(caixa.checked).toBe(false);
  });

  it('o aviso fixo sobre marcar o que foi combinado por telefone aparece nas abas, em todas', async () => {
    const t = await abrir(configuracaoLigada());
    for (const aba of ['servicos', 'quem', 'horarios', 'ia']) {
      await clicar(t, t.el.querySelector(`[data-abas] [data-etapa="${aba}"]`)!);
      expect(t.el.querySelector('[data-aviso-telefone]')?.textContent).toContain(
        'Com a agenda ligada, marque aqui também o que combinar por telefone, para a IA não oferecer horário ocupado.',
      );
    }
  });
});

// O assistente aberto direto no passo 4
async function abrirNoUltimoPasso(config: ReturnType<typeof configuracao>): Promise<Awaited<ReturnType<typeof abrir>>> {
  const t = await abrir(config, { etapa: 'ia' });
  expect(t.el.querySelector('[data-passo="ia"]')).toBeTruthy();
  return t;
}
