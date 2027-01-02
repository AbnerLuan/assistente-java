// Spec AGM no front: os painéis "Mais" e "Filtros" (aria-expanded, Esc, tocar fora, foco) e a contagem dos filtros ativos. Quem os esconde por largura é o CSS,
// que o ambiente de teste não calcula: a medida está em e2e/agenda-no-celular.e2e.ts.
import {
  Tela,
  abrirAgenda,
  clicar,
  comp,
  dialogo,
  estabilizar,
  limparJanelas,
  simularDialogo,
} from '../../test/ag3';

let restaurar: () => void;

beforeEach(() => {
  restaurar = simularDialogo();
});
afterEach(() => {
  limparJanelas();
  restaurar();
});

const LISTA = '/cliente/agenda?visao=lista';
const abrir = (url = LISTA) => abrirAgenda({ url, compromissos: [comp()] });
const um = (t: Tela, seletor: string) => t.el.querySelector<HTMLElement>(seletor)!;

async function esc(t: Tela, alvo: HTMLElement): Promise<void> {
  alvo.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
  await estabilizar(t.fixture, 4);
}

describe('Agenda: "Mais" (CAGM.3 e CAGM.4)', () => {
  it('Marcar fica fora do painel; Bloquear, Lista de espera, Faltas e Configurar ficam dentro', async () => {
    const t = await abrir();
    const itens = um(t, '#cal-mais-itens');
    expect(um(t, '[data-mais]').getAttribute('aria-controls')).toBe('cal-mais-itens');
    expect(itens.querySelector('[data-marcar]')).toBeNull();
    for (const s of ['[data-bloquear]', '[data-espera]', '[data-faltas-link]', '[data-configurar]'])
      expect(itens.querySelector(s)).toBeTruthy();
  });

  it('abre com o foco no primeiro item; Esc fecha e devolve o foco ao botão', async () => {
    const t = await abrir();
    const mais = um(t, '[data-mais]');
    expect(mais.getAttribute('aria-expanded')).toBe('false');
    await clicar(t, mais, t.el);
    expect(mais.getAttribute('aria-expanded')).toBe('true');
    expect(um(t, '#cal-mais-itens').classList).toContain('cal-mais__itens--aberto');
    expect(document.activeElement).toBe(um(t, '[data-bloquear]'));
    await esc(t, um(t, '[data-bloquear]'));
    expect(mais.getAttribute('aria-expanded')).toBe('false');
    expect(document.activeElement).toBe(mais);
  });

  it('tocar fora fecha', async () => {
    const t = await abrir();
    const mais = um(t, '[data-mais]');
    await clicar(t, mais, t.el);
    um(t, 'h1').click();
    await estabilizar(t.fixture, 4);
    expect(mais.getAttribute('aria-expanded')).toBe('false');
  });

  it('Bloquear pelo painel fecha o painel, abre o diálogo e o foco volta ao "Mais" ao fechar', async () => {
    const t = await abrir();
    const mais = um(t, '[data-mais]');
    await clicar(t, mais, t.el);
    await clicar(t, '[data-bloquear]', t.el);
    expect(mais.getAttribute('aria-expanded')).toBe('false');
    expect(dialogo()!.querySelector('[data-dialogo="bloquear"]')).toBeTruthy();
    await clicar(t, '[data-cancelar]', dialogo()!);
    expect(document.activeElement).toBe(mais);
  });
});

describe('Agenda: "Filtros" (CAGM.4 e CAGM.5)', () => {
  it('abre e fecha com aria-expanded; Esc devolve o foco ao botão', async () => {
    const t = await abrir();
    const botao = um(t, '[data-filtros]');
    const painel = um(t, '#cal-filtros-painel');
    for (const s of ['[data-filtro-quem]', '[data-periodo]', '[data-cancelados]'])
      expect(painel.querySelector(s)).toBeTruthy();
    expect(botao.getAttribute('aria-expanded')).toBe('false');
    await clicar(t, botao, t.el);
    expect(botao.getAttribute('aria-expanded')).toBe('true');
    expect(painel.classList).toContain('cal-filtros__painel--aberto');
    await esc(t, um(t, '[data-filtro-quem]'));
    expect(botao.getAttribute('aria-expanded')).toBe('false');
    expect(document.activeElement).toBe(botao);
  });

  it('sem filtro não há contagem; com quem atende, período e cancelados conta 3', async () => {
    const semFiltro = await abrir();
    expect(semFiltro.el.querySelector('[data-filtros-ativos]')).toBeNull();
    const t = await abrir(`${LISTA}&recurso=1&periodo=semana&cancelados=1`);
    expect(um(t, '[data-filtros-ativos]').textContent?.trim()).toBe('3');
    expect(um(t, '[data-filtros]').textContent).toContain('3 ativos');
  });

  it('fora da Lista, período e cancelados não contam; a Semana diz de quem é', async () => {
    const dia = await abrir('/cliente/agenda?visao=dia&periodo=semana&cancelados=1');
    expect(dia.el.querySelector('[data-filtros-ativos]')).toBeNull();
    const semana = await abrir('/cliente/agenda?visao=semana&recurso=1');
    expect(um(semana, '[data-filtros-ativos]').textContent?.trim()).toBe('1');
    expect(um(semana, '[data-de-quem]').textContent).toMatch(/^\s*Agenda de \S/);
  });
});
