// Spec AG3, CAG3.14: a tela relê o período ao voltar o foco e a cada 60 s só com a aba visível; o que outra sessão criou aparece sem recarregar a página; a
// releitura não fecha um diálogo aberto; a linha do "agora" anda a cada minuto.
import { abrirAgenda, clicar, comp, dialogo, digitar, estabilizar, leituras, limparJanelas, simularDialogo } from '../../test/ag3';

let restaurar: () => void;
let visibilidade: 'visible' | 'hidden';

beforeEach(() => {
  restaurar = simularDialogo();
  visibilidade = 'visible';
  Object.defineProperty(document, 'visibilityState', { configurable: true, get: () => visibilidade });
  vi.useFakeTimers({ toFake: ['Date', 'setInterval', 'clearInterval'] });
  vi.setSystemTime(new Date('2026-12-10T12:00:00Z'));
});
afterEach(() => {
  limparJanelas();
  restaurar();
  vi.useRealTimers();
  delete (document as unknown as Record<string, unknown>)['visibilityState'];
});

describe('Agenda: atualização (CAG3.14)', () => {
  it('a cada 60 s com a aba visível relê compromissos e bloqueios; um compromisso criado por outra sessão aparece sem recarregar', async () => {
    const t = await abrirAgenda({ compromissos: [comp()] });
    expect(t.el.querySelectorAll('[data-compromisso]').length).toBe(1);
    vi.advanceTimersByTime(60_000);
    const l = leituras(t.http);
    expect(l.compromissos.length).toBe(1);
    expect(l.bloqueios.length).toBe(1);
    l.compromissos[0].flush([comp(), comp({ id: 2, hora_local: '17:00', hora_fim_local: '17:30', inicio: '2026-12-10T17:00:00-04:00', fim: '2026-12-10T17:30:00-04:00', contato: { nome: 'Bia', telefone: null, conversa_id: null } })]);
    l.bloqueios[0].flush([]);
    await estabilizar(t.fixture, 3);
    expect(t.el.querySelectorAll('[data-compromisso]').length).toBe(2);
    expect(t.el.querySelector('[data-compromisso="2"]')?.getAttribute('aria-label')).toContain('Bia');
  });

  it('com a aba escondida o tempo passa e nada é lido', async () => {
    const t = await abrirAgenda({ compromissos: [comp()] });
    visibilidade = 'hidden';
    vi.advanceTimersByTime(180_000);
    const l = leituras(t.http);
    expect(l.compromissos.length).toBe(0);
    expect(l.bloqueios.length).toBe(0);
  });

  it('ao voltar o foco (visibilitychange visível, ou focus da janela) relê na hora; escondida, não', async () => {
    const t = await abrirAgenda({ compromissos: [comp()] });
    visibilidade = 'hidden';
    document.dispatchEvent(new Event('visibilitychange'));
    expect(leituras(t.http).compromissos.length).toBe(0);
    visibilidade = 'visible';
    document.dispatchEvent(new Event('visibilitychange'));
    expect(leituras(t.http).compromissos.length).toBe(1);
    window.dispatchEvent(new Event('focus'));
    expect(leituras(t.http).compromissos.length).toBe(1);
  });

  it('a releitura não fecha o diálogo aberto nem apaga o que a pessoa digitou', async () => {
    const t = await abrirAgenda({ compromissos: [comp()] });
    await clicar(t, '[data-marcar]', t.el);
    await clicar(t, '[data-contato="novo"]', dialogo()!);
    digitar(dialogo()!.querySelector('[data-campo="nome"]'), 'Ana Souza');
    vi.advanceTimersByTime(60_000);
    const l = leituras(t.http);
    l.compromissos.forEach((r) => r.flush([comp(), comp({ id: 3 })]));
    l.bloqueios.forEach((r) => r.flush([]));
    await estabilizar(t.fixture, 3);
    expect(dialogo()).toBeTruthy();
    expect((dialogo()!.querySelector('[data-campo="nome"]') as HTMLInputElement).value).toBe('Ana Souza');
    expect(t.el.querySelectorAll('[data-compromisso]').length).toBe(2);
  });

  it('a linha do "agora" anda a cada minuto (hora de Manaus)', async () => {
    const t = await abrirAgenda({ compromissos: [] });
    // 12:00Z = 08:00 em Manaus
    expect(t.el.querySelector('[data-agora]')?.getAttribute('data-agora')).toBe('08:00');
    vi.setSystemTime(new Date('2026-12-10T12:01:00Z'));
    vi.advanceTimersByTime(60_000);
    leituras(t.http).compromissos.forEach((r) => r.flush([]));
    await estabilizar(t.fixture, 3);
    expect(t.el.querySelector('[data-agora]')?.getAttribute('data-agora')).toBe('08:02');
  });

  it('uma resposta atrasada de uma leitura antiga não sobrescreve a mais nova', async () => {
    const t = await abrirAgenda({ compromissos: [comp()] });
    vi.advanceTimersByTime(60_000);
    const antiga = leituras(t.http);
    window.dispatchEvent(new Event('focus'));
    const nova = leituras(t.http);
    nova.compromissos[0].flush([comp({ id: 8 })]);
    antiga.compromissos[0].flush([comp({ id: 7 })]);
    await estabilizar(t.fixture, 3);
    expect(t.el.querySelector('[data-compromisso="8"]')).toBeTruthy();
    expect(t.el.querySelector('[data-compromisso="7"]')).toBeNull();
  });
});
