// Spec U5 lote 3, U7 (CAU5.7.1 a CAU5.7.4): um acesso de leitura por visita à ficha do cliente, não um por aba. O pai da ficha (FichaDoClienteRaiz) provê o AcessoNaFicha; as abas o
// reaproveitam; sair da ficha (ou fechar a página) o encerra. API simulada (HttpTestingController); só dados sintéticos.
import { Component, inject } from '@angular/core';
import { HttpTestingController, TestRequest } from '@angular/common/http/testing';
import { RouterTestingHarness } from '@angular/router/testing';
import { Route } from '@angular/router';
import { routes } from '../app.routes';
import { TOKEN_DO_CONTEXTO } from '../core/token-do-contexto';
import { bombear, limparBed, prepararBed } from '../test/spec39';
import { FichaDoClienteRaiz } from './ficha-do-cliente-raiz';
import { AcessoNaFicha } from './qualidade-da-ia/acesso-na-ficha';

const TOKEN_EQUIPE = 'tok';
const TOKEN_VER = 'ACESSO.VER.sintetico';
const TOKEN_EDITAR = 'ACESSO.EDITAR.sintetico';
const EXPIRA = (min: number) => new Date(Date.now() + min * 60_000).toISOString();

// Duas abas de mentira: cada uma, ao nascer, pede o acesso do cliente 2, como as abas de verdade fazem no ngOnInit/effect
@Component({ selector: 'app-aba-um', template: 'aba um' })
class AbaUm {
  readonly acesso = inject(AcessoNaFicha);
  constructor() {
    this.acesso.abrir(2);
  }
}

@Component({ selector: 'app-aba-dois', template: 'aba dois' })
class AbaDois {
  readonly acesso = inject(AcessoNaFicha);
  constructor() {
    this.acesso.abrir(2);
  }
}

@Component({ selector: 'app-fora', template: 'fora' })
class Fora {}

let http: HttpTestingController;
const auth = (r: TestRequest) => r.request.headers.get('Authorization');

beforeEach(() => {
  http = prepararBed({
    relogio: false,
    rotas: [
      {
        path: '',
        component: FichaDoClienteRaiz,
        children: [
          { path: 'equipe/clientes/:id/um', component: AbaUm },
          { path: 'equipe/clientes/:id/dois', component: AbaDois },
          { path: 'equipe/clientes/:id', component: Fora },
        ],
      },
      { path: 'fora', component: Fora },
    ],
  });
});
afterEach(() => {
  limparBed();
  vi.unstubAllGlobals();
});

function acessoDoPai(h: RouterTestingHarness): AcessoNaFicha {
  return h.routeDebugElement!.injector.get(AcessoNaFicha);
}

async function abrirNaAbaUm(): Promise<RouterTestingHarness> {
  const h = await RouterTestingHarness.create();
  await h.navigateByUrl('/equipe/clientes/2/um');
  http.expectOne('/api/equipe/clientes/2/acesso').flush({ token: TOKEN_VER, expira_em: EXPIRA(60), cliente_id: 2, modo: 'ver' });
  await bombear(h.fixture);
  return h;
}

describe('CAU5.7.1 percorrer as abas da ficha abre um acesso só', () => {
  it('a segunda aba reaproveita o acesso aberto pela primeira: nenhum pedido novo, o mesmo token', async () => {
    const h = await abrirNaAbaUm();
    const acesso = acessoDoPai(h);
    expect(acesso.modo()).toBe('ver');
    await h.navigateByUrl('/equipe/clientes/2/dois');
    await bombear(h.fixture);
    http.expectNone('/api/equipe/clientes/2/acesso');
    // trocar de aba não encerra nada
    http.expectNone((r) => r.method === 'DELETE');
    expect(acesso.modo()).toBe('ver');
    expect(h.routeDebugElement!.injector.get(AcessoNaFicha)).toBe(acesso);
    expect(acesso.httpContext().get(TOKEN_DO_CONTEXTO)).toBe(TOKEN_VER);
    // voltar à primeira também não abre outro
    await h.navigateByUrl('/equipe/clientes/2/um');
    await bombear(h.fixture);
    http.expectNone('/api/equipe/clientes/2/acesso');
    http.verify();
  });

  it('duas abas pedindo ao mesmo tempo (a abertura ainda em voo) abrem um acesso só', async () => {
    const h = await RouterTestingHarness.create();
    await h.navigateByUrl('/equipe/clientes/2/um');
    const abertura = http.expectOne('/api/equipe/clientes/2/acesso');
    await h.navigateByUrl('/equipe/clientes/2/dois');
    http.expectNone('/api/equipe/clientes/2/acesso');
    abertura.flush({ token: TOKEN_VER, expira_em: EXPIRA(60), cliente_id: 2, modo: 'ver' });
    await bombear(h.fixture);
    expect(acessoDoPai(h).modo()).toBe('ver');
    http.verify();
  });
});

describe('CAU5.7.2 sair da ficha encerra o acesso (e só então)', () => {
  it('ao sair da ficha manda um DELETE com o token do acesso, nunca o da equipe', async () => {
    const h = await abrirNaAbaUm();
    await h.navigateByUrl('/equipe/clientes/2/dois');
    await bombear(h.fixture);
    http.expectNone((r) => r.method === 'DELETE');
    await h.navigateByUrl('/fora');
    await bombear(h.fixture);
    const fim = http.expectOne((r) => r.method === 'DELETE' && r.url === '/api/equipe/acesso-atual');
    expect(auth(fim)).toBe(`Bearer ${TOKEN_VER}`);
    expect(auth(fim)).not.toContain(TOKEN_EQUIPE);
    fim.flush(null, { status: 204, statusText: 'No Content' });
    http.verify();
  });

  it('fechar ou recarregar a página (pagehide) encerra por fetch com keepalive e o Authorization, uma vez só', async () => {
    const fetchFalso = vi.fn(() => Promise.resolve(new Response(null, { status: 204 })));
    vi.stubGlobal('fetch', fetchFalso);
    const h = await abrirNaAbaUm();
    window.dispatchEvent(new Event('pagehide'));
    expect(fetchFalso).toHaveBeenCalledTimes(1);
    const [url, init] = fetchFalso.mock.calls[0] as unknown as [string, RequestInit];
    expect(url).toBe('/api/equipe/acesso-atual');
    expect(init.method).toBe('DELETE');
    expect(init.keepalive).toBe(true);
    expect((init.headers as Record<string, string>)['Authorization']).toBe(`Bearer ${TOKEN_VER}`);
    // a página saiu: sair da ficha depois não repete o encerramento
    await h.navigateByUrl('/fora');
    await bombear(h.fixture);
    http.expectNone((r) => r.method === 'DELETE');
    window.dispatchEvent(new Event('pagehide'));
    expect(fetchFalso).toHaveBeenCalledTimes(1);
  });

  it('sair da ficha com a abertura ainda em voo: o acesso que chega depois é encerrado, sem ficar órfão', async () => {
    const h = await RouterTestingHarness.create();
    await h.navigateByUrl('/equipe/clientes/2/um');
    const abertura = http.expectOne('/api/equipe/clientes/2/acesso');
    await h.navigateByUrl('/fora');
    await bombear(h.fixture);
    abertura.flush({ token: TOKEN_VER, expira_em: EXPIRA(60), cliente_id: 2, modo: 'ver' });
    const fim = http.expectOne((r) => r.method === 'DELETE');
    expect(auth(fim)).toBe(`Bearer ${TOKEN_VER}`);
  });
});

describe('CAU5.7.3 "Passar a editar" vale só na aba em que foi pedido (decisão: pela segurança)', () => {
  it('ao trocar de aba com o acesso em editar, o editar se encerra e abre-se um acesso de leitura novo', async () => {
    const h = await abrirNaAbaUm();
    const acesso = acessoDoPai(h);
    acesso.passarParaEditar('ajustar o modelo');
    const editar = http.expectOne('/api/equipe/acesso-atual/editar');
    expect(auth(editar)).toBe(`Bearer ${TOKEN_VER}`);
    editar.flush({ token: TOKEN_EDITAR, expira_em: EXPIRA(60), cliente_id: 2, modo: 'editar' });
    expect(acesso.modo()).toBe('editar');
    // o servidor já encerrou o de leitura ao abrir o de editar: nenhum DELETE com o token antigo
    http.expectNone((r) => r.method === 'DELETE');
    await h.navigateByUrl('/equipe/clientes/2/dois');
    const fim = http.expectOne((r) => r.method === 'DELETE' && r.url === '/api/equipe/acesso-atual');
    expect(auth(fim)).toBe(`Bearer ${TOKEN_EDITAR}`);
    http.expectOne('/api/equipe/clientes/2/acesso').flush({ token: 'ACESSO.VER.2', expira_em: EXPIRA(60), cliente_id: 2, modo: 'ver' });
    await bombear(h.fixture);
    expect(acesso.modo()).toBe('ver');
    expect(acesso.httpContext().get(TOKEN_DO_CONTEXTO)).toBe('ACESSO.VER.2');
  });
});

describe('CAU5.7.11 pedido velho, troca de cliente pela rota e acesso vencido com o computador dormindo', () => {
  it('a resposta de um pedido velho (outro cliente) é encerrada e não toca o pedido novo nem o token atual', async () => {
    const h = await RouterTestingHarness.create();
    await h.navigateByUrl('/equipe/clientes/2/um');
    const velho = http.expectOne('/api/equipe/clientes/2/acesso');
    const acesso = acessoDoPai(h);
    acesso.abrir(5);
    const novo = http.expectOne('/api/equipe/clientes/5/acesso');
    // o pedido do cliente 5 chega primeiro; depois o do 2, que não pode limpar nem sobrescrever nada
    novo.flush({ token: 'ACESSO.5', expira_em: EXPIRA(60), cliente_id: 5, modo: 'ver' });
    velho.flush({ token: 'ACESSO.2', expira_em: EXPIRA(60), cliente_id: 2, modo: 'ver' });
    const fim = http.expectOne((r) => r.method === 'DELETE');
    expect(auth(fim)).toBe('Bearer ACESSO.2');
    expect(acesso.httpContext().get(TOKEN_DO_CONTEXTO)).toBe('ACESSO.5');
    // e com o pedido do 5 já respondido, uma terceira chamada para o 5 reaproveita (a resposta velha não limpou nada)
    acesso.abrir(5);
    http.expectNone('/api/equipe/clientes/5/acesso');
  });

  it('trocar de /equipe/clientes/2 para /3 na mesma aba (componente reaproveitado) encerra o do 2 e REABRE o de leitura do 3, com a aba usável', async () => {
    const h = await abrirNaAbaUm();
    await h.navigateByUrl('/equipe/clientes/3/um');
    const fim = http.expectOne((r) => r.method === 'DELETE' && r.url === '/api/equipe/acesso-atual');
    expect(auth(fim)).toBe(`Bearer ${TOKEN_VER}`);
    http.expectOne('/api/equipe/clientes/3/acesso').flush({ token: 'ACESSO.3', expira_em: EXPIRA(60), cliente_id: 3, modo: 'ver' });
    const acesso = acessoDoPai(h);
    expect(acesso.clienteId()).toBe(3);
    expect(acesso.modo()).toBe('ver');
    expect(acesso.httpContext().get(TOKEN_DO_CONTEXTO)).toBe('ACESSO.3');
  });

  it('da aba para a ficha de outro cliente (que não usa o acesso) só encerra, sem abrir acesso à toa', async () => {
    const h = await abrirNaAbaUm();
    await h.navigateByUrl('/equipe/clientes/3');
    http.expectOne((r) => r.method === 'DELETE');
    http.expectNone('/api/equipe/clientes/3/acesso');
    expect(acessoDoPai(h).clienteId()).toBeNull();
  });

  it('passar a editar com o POST em voo e trocar de aba: o editar que chega é encerrado, não guardado, e a aba nova abre outro de leitura', async () => {
    const h = await abrirNaAbaUm();
    const acesso = acessoDoPai(h);
    acesso.passarParaEditar('ajustar o modelo');
    const editar = http.expectOne('/api/equipe/acesso-atual/editar');
    await h.navigateByUrl('/equipe/clientes/2/dois');
    // com o editar em voo o de leitura não é reaproveitado
    http.expectOne((r) => r.method === 'DELETE');
    http.expectOne('/api/equipe/clientes/2/acesso').flush({ token: 'ACESSO.VER.2', expira_em: EXPIRA(60), cliente_id: 2, modo: 'ver' });
    editar.flush({ token: TOKEN_EDITAR, expira_em: EXPIRA(60), cliente_id: 2, modo: 'editar' });
    const orfao = http.expectOne((r) => r.method === 'DELETE');
    expect(auth(orfao)).toBe(`Bearer ${TOKEN_EDITAR}`);
    expect(acesso.modo()).toBe('ver');
    expect(acesso.passando()).toBe(false);
    expect(acesso.httpContext().get(TOKEN_DO_CONTEXTO)).toBe('ACESSO.VER.2');
  });

  it('passar a editar com o POST em voo e trocar de cliente: o editar do 2 não é guardado no 3 e não deixa órfão o de leitura do 3', async () => {
    const h = await abrirNaAbaUm();
    const acesso = acessoDoPai(h);
    acesso.passarParaEditar('ajustar o modelo');
    const editar = http.expectOne('/api/equipe/acesso-atual/editar');
    await h.navigateByUrl('/equipe/clientes/3/um');
    http.expectOne((r) => r.method === 'DELETE');
    http.expectOne('/api/equipe/clientes/3/acesso').flush({ token: 'ACESSO.3', expira_em: EXPIRA(60), cliente_id: 3, modo: 'ver' });
    editar.flush({ token: TOKEN_EDITAR, expira_em: EXPIRA(60), cliente_id: 2, modo: 'editar' });
    expect(auth(http.expectOne((r) => r.method === 'DELETE'))).toBe(`Bearer ${TOKEN_EDITAR}`);
    expect(acesso.clienteId()).toBe(3);
    expect(acesso.modo()).toBe('ver');
    expect(acesso.httpContext().get(TOKEN_DO_CONTEXTO)).toBe('ACESSO.3');
  });

  it('reaproveitar confere o expira_em na hora: com o relógio já além dele (o PC dormiu), abre outro', async () => {
    vi.useFakeTimers({ toFake: ['Date'] });
    const h = await RouterTestingHarness.create();
    await h.navigateByUrl('/equipe/clientes/2/um');
    http.expectOne('/api/equipe/clientes/2/acesso').flush({ token: TOKEN_VER, expira_em: EXPIRA(60), cliente_id: 2, modo: 'ver' });
    vi.setSystemTime(Date.now() + 61 * 60_000);
    await h.navigateByUrl('/equipe/clientes/2/dois');
    http.expectOne((r) => r.method === 'DELETE');
    http.expectOne('/api/equipe/clientes/2/acesso').flush({ token: TOKEN_EDITAR, expira_em: EXPIRA(60), cliente_id: 2, modo: 'ver' });
    expect(acessoDoPai(h).httpContext().get(TOKEN_DO_CONTEXTO)).toBe(TOKEN_EDITAR);
  });
});

describe('CAU5.7.4 acesso vencido e troca de cliente', () => {
  it('com o acesso vencido, a aba seguinte abre outro (a visita continua, o acesso é novo)', async () => {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout', 'Date'] });
    const h = await RouterTestingHarness.create();
    await h.navigateByUrl('/equipe/clientes/2/um');
    http.expectOne('/api/equipe/clientes/2/acesso').flush({ token: TOKEN_VER, expira_em: EXPIRA(1), cliente_id: 2, modo: 'ver' });
    const acesso = acessoDoPai(h);
    await vi.advanceTimersByTimeAsync(61_000);
    expect(acesso.encerrado()).toBe(true);
    await h.navigateByUrl('/equipe/clientes/2/dois');
    http.expectOne('/api/equipe/clientes/2/acesso').flush({ token: TOKEN_EDITAR, expira_em: EXPIRA(60), cliente_id: 2, modo: 'ver' });
    expect(acesso.encerrado()).toBe(false);
    expect(acesso.httpContext().get(TOKEN_DO_CONTEXTO)).toBe(TOKEN_EDITAR);
  });

  it('outro cliente na mesma visita encerra o acesso do anterior e abre o do novo', async () => {
    const h = await abrirNaAbaUm();
    const acesso = acessoDoPai(h);
    acesso.abrir(5);
    const fim = http.expectOne((r) => r.method === 'DELETE');
    expect(auth(fim)).toBe(`Bearer ${TOKEN_VER}`);
    http.expectOne('/api/equipe/clientes/5/acesso').flush({ token: TOKEN_EDITAR, expira_em: EXPIRA(60), cliente_id: 5, modo: 'ver' });
    expect(acesso.clienteId()).toBe(5);
    expect(acesso.httpContext().get(TOKEN_DO_CONTEXTO)).toBe(TOKEN_EDITAR);
  });
});

describe('CAU5.7.1 as rotas da ficha são filhas do pai que provê o acesso', () => {
  const ABAS = ['qualidade-da-ia', 'conversas', 'indicadores', 'envio-em-massa', 'tecnico', 'whatsapp-e-ia'].map((a) => `equipe/clientes/:id/${a}`);

  function achar(lista: Route[], caminho: string): Route | undefined {
    return lista.find((r) => r.path === caminho) ?? lista.map((r) => achar(r.children ?? [], caminho)).find((r) => !!r);
  }

  it('a ficha e as seis abas moram sob a mesma rota sem caminho, que carrega o FichaDoClienteRaiz', () => {
    const pai = routes.flatMap((r) => r.children ?? []).find((r) => r.path === '' && (r.children ?? []).some((f) => f.path === 'equipe/clientes/:id'));
    expect(pai).toBeDefined();
    const caminhos = (pai!.children ?? []).map((f) => f.path);
    expect(caminhos).toEqual(expect.arrayContaining(['equipe/clientes/:id', ...ABAS]));
    // o provedor é do componente: a rota não tem providers (o injetor de rota não é destruído ao sair dela)
    expect(pai!.providers).toBeUndefined();
    for (const a of ABAS) expect(achar(pai!.children ?? [], a)!.providers, a).toBeUndefined();
  });

  it('as abas não provêem o próprio AcessoNaFicha: ele vem do pai', async () => {
    const fs = await import('../test/spec40');
    for (const arquivo of [
      'src/app/equipe/operacao-na-ficha/conversas-do-cliente.ts',
      'src/app/equipe/operacao-na-ficha/indicadores-do-cliente.ts',
      'src/app/equipe/envio-em-massa/envio-em-massa-do-cliente.ts',
      'src/app/equipe/qualidade-da-ia/qualidade-da-ia-do-cliente.ts',
      'src/app/equipe/tecnico/tecnico-do-cliente.ts',
    ]) {
      const codigo = await fs.lerArquivo(arquivo);
      expect(/^\s*AcessoNaFicha,?\s*$/m.test(codigo) || /providers:\s*\[AcessoNaFicha/.test(codigo), arquivo).toBe(false);
    }
  });
});
