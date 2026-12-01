// Spec AG3, CAG3.4: só com teclado, na Lista, chega-se a todo compromisso, todo bloqueio e toda ação, com foco devolvido ao fechar cada diálogo; cada cartão
// tem nome acessível completo; situação e origem nunca dependem só de cor; a grade tem os traços escondidos do leitor de tela e o link "Ver em lista".
import { abrirAgenda, bloq, clicar, comp, dialogo, estabilizar, limparJanelas, simularDialogo, texto } from '../../test/ag3';

let restaurar: () => void;
beforeEach(() => (restaurar = simularDialogo()));
afterEach(() => {
  limparJanelas();
  restaurar();
});

const MANHA = comp({ id: 1, hora_local: '09:00', hora_fim_local: '10:00', inicio: '2026-12-10T09:00:00-04:00', fim: '2026-12-10T10:00:00-04:00', contato: { nome: 'Bia', telefone: null, conversa_id: null } });
const TARDE = comp({ id: 2, origem: 'ia', situacao: 'pendente', acoes: ['aprovar', 'mover', 'cancelar'] });
const ENCAIXE = comp({ id: 3, encaixe: true, hora_local: '15:00', contato: { nome: 'Caio', telefone: null, conversa_id: null } });
const LISTA = '/cliente/agenda?visao=lista&data=2026-12-10';

const focaveis = (raiz: Element): Element[] => Array.from(raiz.querySelectorAll('button:not([disabled]), a[href], input:not([disabled]), select:not([disabled])'));

describe('Agenda: acessibilidade (CAG3.4)', () => {
  it('cada cartão é um <button> com o nome acessível completo, na ordem de horário do Tab (mesmo se o servidor mandar fora de ordem)', async () => {
    const t = await abrirAgenda({ url: LISTA, compromissos: [TARDE, MANHA, ENCAIXE] });
    const cartoes = Array.from(t.el.querySelectorAll('[data-lista] [data-compromisso]'));
    expect(cartoes.map((c) => c.tagName)).toEqual(['BUTTON', 'BUTTON', 'BUTTON']);
    expect(cartoes.map((c) => c.getAttribute('data-compromisso'))).toEqual(['1', '2', '3']);
    expect(cartoes[0].getAttribute('aria-label')).toBe('09:00 a 10:00, Bia, Limpeza de pele, com Carla, marcado pelo painel, marcado');
    expect(cartoes[1].getAttribute('aria-label')).toBe('15:00 a 16:00, Ana, Limpeza de pele, com Carla, marcado pela IA, pendente');
    expect(cartoes[2].getAttribute('aria-label')).toContain('encaixe');
  });

  it('o Tab da Lista passa por cada cartão, cada ação e cada bloqueio, na ordem do dia, sem armadilha', async () => {
    const t = await abrirAgenda({ url: LISTA, compromissos: [TARDE, MANHA], bloqueios: [bloq({ id: 9, inicio: '2026-12-10T12:00:00-04:00', fim: '2026-12-10T13:00:00-04:00', motivo: 'Almoço' })] });
    const ordem = focaveis(t.el.querySelector('[data-lista]')!).map((e) => e.getAttribute('data-compromisso') ?? e.getAttribute('data-bloqueio') ?? e.getAttribute('data-acao'));
    // Bia (09:00): confirmar, mover, cancelar; bloqueio 9 (12:00); Ana (15:00): aprovar, mover, cancelar
    expect(ordem).toEqual(['1', 'confirmar', 'mover', 'cancelar', '9', '2', 'aprovar', 'mover', 'cancelar']);
    for (const e of focaveis(t.el.querySelector('[data-lista]')!)) {
      expect(e.getAttribute('tabindex') ?? '0', 'nenhum tabindex positivo').not.toMatch(/^[1-9]/);
    }
  });

  it('cada ação da Lista tem nome acessível completo (qual ação, de qual horário) e o grupo diz de quem são', async () => {
    const t = await abrirAgenda({ url: LISTA, compromissos: [TARDE] });
    const aprovar = t.el.querySelector('[data-lista] [data-acao="aprovar"]')!;
    expect(aprovar.getAttribute('aria-label')).toBe('Aprovar: 15:00 a 16:00, Ana, Limpeza de pele, com Carla, marcado pela IA, pendente');
    expect(t.el.querySelector('[data-lista] [role="group"]')?.getAttribute('aria-label')).toContain('Ações de 15:00 a 16:00, Ana');
    const bloqueio = await abrirAgenda({ url: LISTA, bloqueios: [bloq({ id: 9 })] });
    expect(bloqueio.el.querySelector('[data-lista] [data-bloqueio="9"]')?.getAttribute('aria-label')).toBe('Bloqueado, 10:00 a 12:00, Carla, Reunião. Abrir para remover o bloqueio');
  });

  it('situação e origem aparecem em texto, não só em cor; "Marcado" não leva selo; "Encaixe" aparece', async () => {
    const t = await abrirAgenda({ url: LISTA, compromissos: [MANHA, TARDE, ENCAIXE, comp({ id: 4, situacao: 'faltou', acoes: [], hora_local: '17:00' })] });
    const cartao = (id: number) => t.el.querySelector(`[data-lista] [data-compromisso="${id}"]`)!;
    expect(texto(cartao(2).querySelector('[data-origem]'))).toBe('IA');
    expect(texto(cartao(2).querySelector('[data-selo-situacao]'))).toBe('Pendente');
    expect(texto(cartao(1).querySelector('[data-origem]'))).toBe('Painel');
    expect(cartao(1).querySelector('[data-selo-situacao]')).toBeNull();
    expect(texto(cartao(3).querySelector('[data-encaixe]'))).toBe('Encaixe');
    expect(texto(cartao(4).querySelector('[data-selo-situacao]'))).toBe('Faltou');
    // o ícone nunca é a única informação: está escondido do leitor de tela e o rótulo está no texto
    expect(cartao(2).querySelector('.cal-selo i')?.getAttribute('class')).toContain('pi');
  });

  it('a grade esconde os traços do leitor de tela, não repete o texto dos cartões e oferece "Ver em lista" no topo', async () => {
    const t = await abrirAgenda({ compromissos: [MANHA] });
    expect(t.el.querySelector('.cal-horas')?.getAttribute('aria-hidden')).toBe('true');
    expect(Array.from(t.el.querySelectorAll('.cal-traco')).every((n) => n.getAttribute('aria-hidden') === 'true')).toBe(true);
    // os textos visuais do cartão ficam escondidos: o leitor lê só o aria-label
    expect(Array.from(t.el.querySelectorAll('[data-compromisso="1"] > span')).every((n) => n.getAttribute('aria-hidden') === 'true')).toBe(true);
    const ver = t.el.querySelector('[data-ver-em-lista]') as HTMLAnchorElement;
    expect(ver).toBeTruthy();
    expect(ver.classList.contains('otz-pular')).toBe(true);
    await clicar(t, ver, t.el);
    expect(t.el.querySelector('[data-lista]')).toBeTruthy();
    expect(t.el.querySelector('[data-ver-em-lista]')).toBeNull();
  });

  it('o foco volta ao cartão ao fechar o detalhe, por Esc (cancel) ou pelo botão Fechar', async () => {
    const t = await abrirAgenda({ url: LISTA, compromissos: [MANHA] });
    const cartao = t.el.querySelector('[data-lista] [data-compromisso="1"]') as HTMLElement;
    cartao.focus();
    await clicar(t, cartao, t.el);
    const d = dialogo()!;
    expect(d.getAttribute('role')).toBe('dialog');
    expect(d.getAttribute('aria-labelledby')).toBe('cal-detalhe-titulo');
    expect(d.querySelector('#cal-detalhe-titulo')).toBeTruthy();
    // Esc: o <dialog> dispara `cancel`
    d.dispatchEvent(new Event('cancel', { cancelable: true }));
    await estabilizar(t.fixture, 3);
    expect(dialogo()).toBeNull();
    expect(document.activeElement).toBe(cartao);

    cartao.focus();
    await clicar(t, cartao, t.el);
    await clicar(t, '[data-fechar]', dialogo()!);
    expect(document.activeElement).toBe(cartao);
  });

  it('o foco volta ao botão que abriu Marcar e Bloquear, e todos os campos dos diálogos têm rótulo', async () => {
    const t = await abrirAgenda({ url: LISTA, compromissos: [MANHA] });
    for (const [botao, dialogoId] of [['[data-marcar]', 'cal-marcar-titulo'], ['[data-bloquear]', 'cal-bloquear-titulo']] as const) {
      const abre = t.el.querySelector(botao) as HTMLElement;
      abre.focus();
      await clicar(t, abre, t.el);
      const d = dialogo()!;
      expect(d.getAttribute('aria-labelledby')).toBe(dialogoId);
      for (const campo of Array.from(d.querySelectorAll('input:not([type="radio"]):not([type="checkbox"]), select, textarea'))) {
        const id = campo.getAttribute('id');
        expect(id && d.querySelector(`label[for="${id}"]`), `rótulo de ${id}`).toBeTruthy();
      }
      d.dispatchEvent(new Event('cancel', { cancelable: true }));
      await estabilizar(t.fixture, 3);
      expect(document.activeElement).toBe(abre);
    }
  });

  it('o topo tem rótulos: navegação, visões com aria-pressed, setas com nome e período anunciado', async () => {
    const t = await abrirAgenda({ url: LISTA, compromissos: [] });
    expect(t.el.querySelector('[data-anterior]')?.getAttribute('aria-label')).toBe('Dia anterior');
    expect(t.el.querySelector('[data-proximo]')?.getAttribute('aria-label')).toBe('Próximo dia');
    expect(t.el.querySelector('[data-visoes]')?.getAttribute('role')).toBe('group');
    expect(t.el.querySelector('[data-periodo-atual]')?.getAttribute('aria-live')).toBe('polite');
    expect(texto(t.el.querySelector('[data-periodo-atual]'))).toBe('Hoje, quinta, 10/12');
    expect(t.el.querySelector('label[for="cal-data"]')).toBeTruthy();
    expect(t.el.querySelector('[data-lista-vazia]')).toBeTruthy();
  });
});
