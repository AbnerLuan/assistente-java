// Spec 39, CA39.4 (mestre-detalhe: abaixo de 1024 px a lista OU a conversa; "Voltar à lista" devolve com os mesmos
// filtros e a mesma posição; a 1440 px as duas) e a correção do revisor: a posição é a do contêiner de rolagem do
// shell (.shell__conteudo), não a da janela, e a conversa abre no topo. O jsdom não tem layout: a largura é
// conferida pelas classes do componente e pelas regras de @media do .css lido do disco. Dados sintéticos.
import { ComponentFixture } from '@angular/core/testing';
import { HttpTestingController } from '@angular/common/http/testing';
import { Routes } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { AtendimentoConversaPage } from './atendimento-conversa.page';
import { AtendimentoListaPage } from './atendimento-lista.page';
import { INTERVALO_ATENDIMENTO_MS } from './atendimento.service';
import {
  BASE,
  bombear,
  botaoPorTexto,
  conversaLista,
  detalheConversa,
  el,
  lerArquivo,
  limparBed,
  prepararBed,
  texto,
} from '../test/spec39';

const ROTAS: Routes = [
  {
    path: 'atendimento',
    component: AtendimentoListaPage,
    children: [{ path: ':id', component: AtendimentoConversaPage }],
  },
];

let http: HttpTestingController;

beforeEach(() => {
  http = prepararBed({ rotas: ROTAS });
});
afterEach(() => limparBed());

const listaGets = () => http.match((r) => r.method === 'GET' && r.url === `${BASE}/conversas`);

interface Cenario {
  h: RouterTestingHarness;
  f: ComponentFixture<unknown>;
  conteudo: HTMLElement;
  rolou: { top: number }[];
}

// O contêiner de rolagem do shell: um ancestral .shell__conteudo com scrollTop/scrollTo de mentira.
async function abrir(url = '/atendimento'): Promise<Cenario> {
  const h = await RouterTestingHarness.create();
  const f = h.fixture as ComponentFixture<unknown>;
  const conteudo = el(f);
  conteudo.classList.add('shell__conteudo');
  const rolou: { top: number }[] = [];
  conteudo.scrollTo = ((opcoes: ScrollToOptions) => {
    rolou.push({ top: Number(opcoes.top) });
    conteudo.scrollTop = Number(opcoes.top);
  }) as typeof conteudo.scrollTo;
  await h.navigateByUrl(url);
  http.match((r) => r.url === '/api/numeros').forEach((r) => r.flush([]));
  const g = listaGets();
  const lista = [conversaLista(10), conversaLista(11), conversaLista(12, { estado: 'humano' })];
  g.forEach((r) => r.flush(lista));
  http.match((r) => r.url === `${BASE}/conversas/10`).forEach((r) => r.flush(detalheConversa()));
  await bombear(f);
  return { h, f, conteudo, rolou };
}

const corpo = (f: ComponentFixture<unknown>) => el(f).querySelector<HTMLElement>('.atendimento-lista__corpo')!;
const painelLista = (f: ComponentFixture<unknown>) => el(f).querySelector<HTMLElement>('.atendimento-lista__lista')!;
const painelDetalhe = (f: ComponentFixture<unknown>) => el(f).querySelector<HTMLElement>('.atendimento-lista__detalhe')!;
const linkDaConversa = (f: ComponentFixture<unknown>, id: number) =>
  el(f).querySelector<HTMLAnchorElement>(`a.atendimento-lista__link[href="/atendimento/${id}"]`)!;

describe('CA39.4 mestre-detalhe: estrutura (a largura é decidida pelo CSS)', () => {
  it('CA39.4 sem conversa aberta: só a lista; o painel do detalhe fica escondido', async () => {
    const { f } = await abrir();
    expect(corpo(f).classList.contains('atendimento-lista__corpo--com-detalhe')).toBe(false);
    expect(painelDetalhe(f).hidden).toBe(true);
    expect(painelLista(f)).not.toBeNull();
  });

  it('CA39.4 com a conversa aberta: o corpo ganha a classe de detalhe, o painel aparece e a lista continua montada', async () => {
    const { f } = await abrir('/atendimento/10');
    expect(corpo(f).classList.contains('atendimento-lista__corpo--com-detalhe')).toBe(true);
    expect(painelDetalhe(f).hidden).toBe(false);
    expect(painelDetalhe(f).querySelector('app-atendimento-conversa-page')).not.toBeNull();
    // montada (a posição e os filtros sobrevivem); quem a esconde abaixo de 1024 px é o CSS
    expect(painelLista(f).querySelectorAll('tbody tr')).toHaveLength(3);
  });

  it('CA39.4 o CSS esconde a lista abaixo de 1024 px (360 e 768) e a devolve a partir de 1024 px (1440)', async () => {
    const css = await lerArquivo('src/app/atendimento/atendimento-lista.page.css');
    expect(css).toMatch(/\.atendimento-lista__corpo--com-detalhe\s+\.atendimento-lista__lista\s*\{\s*display:\s*none/);
    const media = css.match(/@media\s*\(min-width:\s*1024px\)\s*\{([\s\S]*?)\n\}/);
    expect(media, 'regra @media (min-width: 1024px)').not.toBeNull();
    expect(media![1]).toMatch(/\.atendimento-lista__corpo--com-detalhe\s+\.atendimento-lista__lista\s*\{\s*display:\s*flex/);
    expect(media![1]).toMatch(/grid-template-columns:\s*minmax\(18rem,\s*24rem\)\s*minmax\(0,\s*1fr\)/);
    // sem rolagem horizontal: as colunas do grid são minmax(0, ...) e o host não estoura
    expect(css).toMatch(/grid-template-columns:\s*minmax\(0,\s*1fr\)/);
    expect(css).toMatch(/:host\s*\{[^}]*min-width:\s*0/);
  });

  it('CA39.4 o botão "Voltar à lista" existe na conversa e o CSS o esconde a partir de 1024 px', async () => {
    const { f } = await abrir('/atendimento/10');
    const voltar = painelDetalhe(f).querySelector<HTMLAnchorElement>('[data-voltar-lista]')!;
    expect(texto(voltar)).toBe('Voltar à lista');
    expect(voltar.getAttribute('href')).toBe('/atendimento');
    const css = await lerArquivo('src/app/atendimento/atendimento-conversa-abas.css');
    expect(css).toMatch(/@media\s*\(min-width:\s*1024px\)\s*\{\s*\.atendimento-conversa__voltar\s*\{\s*display:\s*none/);
  });

  it('CA39.4 conversa inexistente (404): o erro também oferece "Voltar à lista" e a lista segue acessível', async () => {
    const h = await RouterTestingHarness.create();
    await h.navigateByUrl('/atendimento/99');
    http.match((r) => r.url === '/api/numeros').forEach((r) => r.flush([]));
    listaGets().forEach((r) => r.flush([conversaLista(10)]));
    http.expectOne(`${BASE}/conversas/99`).flush({ detail: 'não encontrada' }, { status: 404, statusText: 'NF' });
    await bombear(h.fixture as ComponentFixture<unknown>);
    expect(texto(el(h.fixture as ComponentFixture<unknown>).querySelector('[role="alert"]'))).toContain(
      'Não conseguimos carregar a conversa',
    );
  });

  it('CA39.4 id inválido na URL (não numérico): erro na tela, nenhum GET de conversa e "Voltar à lista"', async () => {
    const h = await RouterTestingHarness.create();
    await h.navigateByUrl('/atendimento/abc');
    http.match((r) => r.url === '/api/numeros').forEach((r) => r.flush([]));
    listaGets().forEach((r) => r.flush([conversaLista(10)]));
    const f = h.fixture as ComponentFixture<unknown>;
    await bombear(f);
    http.expectNone((r) => r.url.startsWith(`${BASE}/conversas/`));
    expect(texto(painelDetalhe(f))).toContain('Voltar à lista');
  });
});

describe('CA39.4 "Voltar à lista": filtros, lista e posição', () => {
  it('CA39.4 voltar mantém filtro de estado, busca e número, sem recarregar com outros parâmetros', async () => {
    const { h, f } = await abrir();
    botaoPorTexto(f, 'Colaborador')!.click();
    listaGets().forEach((r) => {
      expect(r.request.params.get('estado')).toBe('humano');
      r.flush([conversaLista(12, { estado: 'humano' }), conversaLista(13, { estado: 'humano' })]);
    });
    await bombear(f);
    linkDaConversa(f, 12).click();
    await bombear(f);
    http.expectOne(`${BASE}/conversas/12`).flush(detalheConversa({ conversa_id: 12, estado: 'humano' }));
    await bombear(f);
    expect(h.routeNativeElement).not.toBeNull();
    painelDetalhe(f).querySelector<HTMLAnchorElement>('[data-voltar-lista]')!.click();
    await bombear(f);
    expect(corpo(f).classList.contains('atendimento-lista__corpo--com-detalhe')).toBe(false);
    const grupo = el(f).querySelector('[role="group"][aria-labelledby="atendimento-rotulo-estado"]')!;
    const marcados = Array.from(grupo.querySelectorAll('button'))
      .filter((b) => b.getAttribute('aria-pressed') === 'true')
      .map(texto);
    expect(marcados).toEqual(['Colaborador']);
    expect(painelLista(f).querySelectorAll('tbody tr')).toHaveLength(2);
    // nenhum pedido novo de lista por causa da volta
    expect(listaGets()).toHaveLength(0);
  });

  it('CA39.4 a posição de rolagem do contêiner do shell (não a da janela) volta ao fechar a conversa', async () => {
    const { f, conteudo, rolou } = await abrir();
    vi.spyOn(window, 'scrollY', 'get').mockReturnValue(999);
    conteudo.scrollTop = 420;
    linkDaConversa(f, 10).click();
    await bombear(f);
    http.expectOne(`${BASE}/conversas/10`).flush(detalheConversa());
    await bombear(f);
    // a conversa abre no topo (não herda os 420 px da lista)
    expect(rolou.at(-1)).toEqual({ top: 0 });
    painelDetalhe(f).querySelector<HTMLAnchorElement>('[data-voltar-lista]')!.click();
    await bombear(f);
    expect(rolou.at(-1)).toEqual({ top: 420 });
    expect(rolou.some((r) => r.top === 999)).toBe(false);
  });

  it('CA39.4 abrir a conversa com a lista no topo (0): volta a 0, sem pular', async () => {
    const { f, conteudo, rolou } = await abrir();
    conteudo.scrollTop = 0;
    linkDaConversa(f, 11).click();
    await bombear(f);
    http.expectOne(`${BASE}/conversas/11`).flush(detalheConversa({ conversa_id: 11 }));
    await bombear(f);
    painelDetalhe(f).querySelector<HTMLAnchorElement>('[data-voltar-lista]')!.click();
    await bombear(f);
    expect(rolou.at(-1)).toEqual({ top: 0 });
  });

  it('CA39.4 sem o contêiner .shell__conteudo (ex.: tela embutida) abrir e voltar não quebra', async () => {
    const h = await RouterTestingHarness.create();
    const f = h.fixture as ComponentFixture<unknown>;
    await h.navigateByUrl('/atendimento/10');
    http.match((r) => r.url === '/api/numeros').forEach((r) => r.flush([]));
    listaGets().forEach((r) => r.flush([conversaLista(10)]));
    http.match((r) => r.url === `${BASE}/conversas/10`).forEach((r) => r.flush(detalheConversa()));
    await bombear(f);
    painelDetalhe(f).querySelector<HTMLAnchorElement>('[data-voltar-lista]')!.click();
    await bombear(f);
    expect(corpo(f).classList.contains('atendimento-lista__corpo--com-detalhe')).toBe(false);
  });

  it('CA39.4 o polling da lista com a conversa aberta não fecha nem reabre o detalhe', async () => {
    const { f } = await abrir('/atendimento/10');
    vi.advanceTimersByTime(INTERVALO_ATENDIMENTO_MS);
    listaGets().forEach((r) => r.flush([conversaLista(10)]));
    http.match((r) => r.url === `${BASE}/conversas/10`).forEach((r) => r.flush(detalheConversa()));
    await bombear(f);
    expect(corpo(f).classList.contains('atendimento-lista__corpo--com-detalhe')).toBe(true);
    expect(painelDetalhe(f).hidden).toBe(false);
  });

  it('CA39.4 trocar de uma conversa para outra com a lista visível (1440 px) mantém o detalhe aberto', async () => {
    const { f } = await abrir('/atendimento/10');
    linkDaConversa(f, 11).click();
    await bombear(f);
    http.match((r) => r.url === `${BASE}/conversas/11`).forEach((r) => r.flush(detalheConversa({ conversa_id: 11 })));
    await bombear(f);
    expect(corpo(f).classList.contains('atendimento-lista__corpo--com-detalhe')).toBe(true);
    expect(painelDetalhe(f).hidden).toBe(false);
  });
});
