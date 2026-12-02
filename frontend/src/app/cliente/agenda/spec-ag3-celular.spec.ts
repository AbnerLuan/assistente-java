// Spec AG3, CAG3.3 no front: abaixo de 640 px a Lista é a visão padrão e nela se faz tudo o que a grade faz (marcar, abrir detalhe, cada ação, mover, cancelar
// com aviso, bloquear e remover bloqueio); nada com largura fixa. O ambiente de teste não calcula layout: confere-se a estrutura e as regras de CSS que
// produzem a medida (como em spec-ag2-celular); a medida em 360 px está nas capturas do smoke.
import { lerArquivo as ler } from '../../test/spec40';
import { Tela, abrirAgenda, bloq, calendario, clicar, comp, dialogo, estabilizar, limparJanelas, pedido, simularDialogo } from '../../test/ag3';
import { LARGURA_DO_CELULAR } from './agenda.page';

async function lerArquivo(relativo: string): Promise<string> {
  try {
    return await ler(relativo);
  } catch {
    return ler(relativo.replace(/^src\//, ''));
  }
}

let restaurar: () => void;
let original: typeof window.matchMedia | undefined;

function larguraDoAparelho(estreita: boolean): void {
  Object.defineProperty(window, 'matchMedia', {
    configurable: true,
    writable: true,
    value: (media: string) => ({ matches: estreita && media === LARGURA_DO_CELULAR, media, addEventListener: () => undefined, removeEventListener: () => undefined }),
  });
}

beforeEach(() => {
  restaurar = simularDialogo();
  original = window.matchMedia;
});
afterEach(() => {
  limparJanelas();
  restaurar();
  Object.defineProperty(window, 'matchMedia', { configurable: true, writable: true, value: original });
});

const NO_CELULAR = '/cliente/agenda';

describe('Agenda: celular (CAG3.3)', () => {
  it('o CSS do calendário não tem largura, margem ou rolagem horizontal fixas, e as linhas quebram', async () => {
    const arquivos = ['pagina', 'dialogo', 'sugestoes', 'pendentes', 'grade', 'agora', 'cartao', 'bloqueio', 'lista'];
    const css = (await Promise.all(arquivos.map((n) => lerArquivo(`src/app/cliente/agenda/cal-${n}.css`)))).join(' ');
    expect(css).not.toMatch(/(^|[^-])width:\s*\d+px/);
    expect(css).not.toMatch(/min-width:\s*\d+(\.\d+)?(px|rem)/);
    expect(css).not.toMatch(/overflow-x:\s*(scroll|auto)/);
    expect(css).not.toMatch(/white-space:\s*nowrap/);
    expect(css).toMatch(/\.cal-navegacao[^{]*\{[^}]*flex-wrap:\s*wrap/);
    expect(css).toMatch(/\.cal-lista__item\s*\{[^}]*min-width:\s*0/);
    expect(css).toMatch(/\.cal-dialogo\s*\{[^}]*min-width:\s*0/);
    expect(css).toMatch(/\.cal-grade\s*\{[^}]*min-width:\s*0/);
    // as colunas da grade encolhem
    expect(css).toMatch(/grid-template-columns:[^;]*minmax\(0,\s*1fr\)/);
  });

  it('em largura de celular, sem ?visao= na URL a Lista é a visão padrão; em tela larga, o Dia', async () => {
    larguraDoAparelho(true);
    const celular = await abrirAgenda({ url: NO_CELULAR, compromissos: [comp()] });
    expect(celular.el.querySelector('[data-lista]')).toBeTruthy();
    expect(celular.el.querySelector('[data-grade]')).toBeNull();
    expect(celular.el.querySelector('[data-visao="lista"]')?.getAttribute('aria-pressed')).toBe('true');
    larguraDoAparelho(false);
    const larga = await abrirAgenda({ url: NO_CELULAR, compromissos: [comp()] });
    expect(larga.el.querySelector('[data-grade]')).toBeTruthy();
    expect(larga.el.querySelector('[data-visao="dia"]')?.getAttribute('aria-pressed')).toBe('true');
  });

  it('a visão escolhida na URL vale em qualquer largura (a Lista é escolhível em tela larga)', async () => {
    larguraDoAparelho(false);
    const t = await abrirAgenda({ url: '/cliente/agenda?visao=lista', compromissos: [comp()] });
    expect(t.el.querySelector('[data-lista]')).toBeTruthy();
  });

  async function abrirLista(extra: Parameters<typeof abrirAgenda>[0] = {}): Promise<Tela> {
    larguraDoAparelho(true);
    return abrirAgenda({ url: NO_CELULAR, compromissos: [comp({ contato: { nome: 'Ana', telefone: null, conversa_id: 7 }, acoes: ['confirmar', 'mover', 'cancelar'] })], ...extra });
  }

  it('na Lista: marcar (botão do topo), abrir o detalhe, e cada ação válida do compromisso estão ao alcance, sem grade', async () => {
    const t = await abrirLista();
    expect(t.el.querySelector('[data-marcar]')).toBeTruthy();
    expect(t.el.querySelector('[data-bloquear]')).toBeTruthy();
    const botoes = Array.from(t.el.querySelectorAll('[data-lista] [data-acao]')).map((b) => b.getAttribute('data-acao'));
    expect(botoes).toEqual(['confirmar', 'mover', 'cancelar']);
    expect(t.el.querySelector('[data-lista] [data-abrir-conversa]')?.getAttribute('href')).toBe('/cliente/conversas/7');
    await clicar(t, '[data-lista] [data-compromisso="1"]', t.el);
    expect(dialogo()!.querySelector('[data-dialogo="detalhe"]')).toBeTruthy();
  });

  it('na Lista: confirmar presença chama a rota e relê', async () => {
    const t = await abrirLista();
    await clicar(t, '[data-lista] [data-acao="confirmar"]', t.el);
    pedido(t.http, 'POST', '/compromissos/1/confirmar').flush(comp());
    await estabilizar(t.fixture, 4);
    expect(t.http.match((r) => r.url.endsWith('/compromissos') && r.method === 'GET').length).toBe(1);
  });

  it('na Lista: mover e cancelar com aviso abrem os diálogos e completam', async () => {
    const t = await abrirLista();
    await clicar(t, '[data-lista] [data-acao="mover"]', t.el);
    expect(dialogo()!.querySelector('[data-dialogo="mover"]')).toBeTruthy();
    await clicar(t, '[data-cancelar]', dialogo()!);
    expect(dialogo()).toBeNull();
    await clicar(t, '[data-lista] [data-acao="cancelar"]', t.el);
    const d = dialogo()!;
    expect((d.querySelector('[data-avisar]') as HTMLInputElement).checked).toBe(true);
    await clicar(t, '[data-confirmar-cancelamento]', d);
    pedido(t.http, 'POST', '/compromissos/1/cancelar').flush({ compromisso: comp({ situacao: 'cancelado', acoes: [] }), aviso: 'enviado' });
    await estabilizar(t.fixture, 4);
    expect(dialogo()).toBeNull();
  });

  it('na Lista: o bloqueio aparece como item e dá para removê-lo; bloquear abre o diálogo', async () => {
    const t = await abrirLista({ bloqueios: [bloq({ id: 4, motivo: 'Feriado', recurso_id: null, inicio: '2026-12-10T00:00:00-04:00', fim: '2026-12-11T00:00:00-04:00' })] });
    const item = t.el.querySelector('[data-lista] [data-bloqueio="4"]')!;
    expect(item.getAttribute('aria-label')).toContain('Bloqueado, dia inteiro, agenda toda, Feriado');
    t.confirmacao.resposta = true;
    await clicar(t, item, t.el);
    pedido(t.http, 'DELETE', '/bloqueios/4').flush(null, { status: 204, statusText: 'No Content' });
    await estabilizar(t.fixture, 4);
    await clicar(t, '[data-bloquear]', t.el);
    expect(dialogo()!.querySelector('[data-dialogo="bloquear"]')).toBeTruthy();
  });

  it('todos os diálogos usam o contêiner que encolhe (cal-dialogo) e campos em linhas que quebram (agenda-linha)', async () => {
    const t = await abrirLista();
    await clicar(t, '[data-marcar]', t.el);
    const marcar = dialogo()!;
    expect(marcar.querySelector('.cal-dialogo')).toBeTruthy();
    expect(marcar.querySelector('.agenda-linha')).toBeTruthy();
    expect(marcar.querySelectorAll('input[style*="width"], select[style*="width"]').length).toBe(0);
    await clicar(t, '[data-cancelar]', marcar);
    await clicar(t, '[data-bloquear]', t.el);
    expect(dialogo()!.querySelector('.cal-dialogo .agenda-linha')).toBeTruthy();
  });

  it('o Dia e a Semana existem em tela larga com as colunas que encolhem (estrutura em grade com minmax)', async () => {
    larguraDoAparelho(false);
    const dia = await abrirAgenda({ url: '/cliente/agenda?visao=dia', calendario: calendario() });
    expect(dia.el.querySelectorAll('[data-coluna]').length).toBe(2);
    const semana = await abrirAgenda({ url: '/cliente/agenda?visao=semana' });
    expect(semana.el.querySelectorAll('[data-coluna]').length).toBe(7);
  });
});

describe('Agenda: celular, correções do smoke', () => {
  it('Semana em tela estreita vira a lista agrupada por dia, só de quem está escolhido', async () => {
    larguraDoAparelho(true);
    const t = await abrirAgenda({
      url: '/cliente/agenda?visao=semana&data=2026-12-10&recurso=1',
      compromissos: [comp({ id: 1 }), comp({ id: 2, recursos: [{ id: 2, tipo: 'profissional', nome: 'Davi' }] })],
    });
    expect(t.el.querySelector('[data-grade]')).toBeNull();
    expect(t.el.querySelector('[data-lista]')).toBeTruthy();
    // a Lista só mostra os dias que têm algo: o do compromisso de Carla (o de Davi não entra)
    expect(t.el.querySelectorAll('[data-dia]').length).toBe(1);
    expect(t.el.querySelector('[data-compromisso="1"]')).toBeTruthy();
    expect(t.el.querySelector('[data-compromisso="2"]')).toBeNull();
    larguraDoAparelho(false);
    const larga = await abrirAgenda({ url: '/cliente/agenda?visao=semana&data=2026-12-10&recurso=1', compromissos: [comp({ id: 1 })] });
    expect(larga.el.querySelector('[data-grade]')).toBeTruthy();
  });

  it('o cartão da grade mede o intervalo e se compacta pela altura que sobra; o detalhe empilha rótulo e valor em tela estreita', async () => {
    const cartao = await lerArquivo('src/app/cliente/agenda/cal-cartao.css');
    expect(cartao).toMatch(/:host\s*\{[^}]*height:\s*100%/);
    expect(cartao).toMatch(/:host-context\(\.cal-posicao\)\s*\{[^}]*container-type:\s*size/);
    expect(cartao).toMatch(/@container \(max-height:[^)]*\)/);
    const dialogo = await lerArquivo('src/app/cliente/agenda/cal-dialogo.css');
    expect(dialogo).toMatch(/@media \(max-width:[^)]*\)\s*\{\s*\.cal-detalhe\s*\{[^}]*grid-template-columns:\s*minmax\(0,\s*1fr\)/);
    const lista = await lerArquivo('src/app/cliente/agenda/cal-lista.css');
    expect(lista).toMatch(/\.cal-bloqueio\.cal-bloqueio--lista\s*\{[^}]*position:\s*static/);
  });

  it('o topo: ‹ Hoje › juntos num grupo e o segmentado Dia/Semana/Lista numa linha só', async () => {
    const t = await abrirAgenda({});
    const passos = t.el.querySelector('.cal-navegacao__passos');
    expect(passos?.querySelector('[data-anterior]')).toBeTruthy();
    expect(passos?.querySelector('[data-hoje]')).toBeTruthy();
    expect(passos?.querySelector('[data-proximo]')).toBeTruthy();
    const pagina = await lerArquivo('src/app/cliente/agenda/cal-pagina.css');
    expect(pagina).toMatch(/\.cal-visoes\s*\{[^}]*flex-wrap:\s*nowrap/);
  });
});
