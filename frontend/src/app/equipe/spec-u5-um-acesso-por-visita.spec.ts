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

describe('CAU5.7.3 "Passar a editar" vale para a visita inteira', () => {
  it('depois de passar a editar, a outra aba segue em editar, sem abrir acesso de leitura de novo', async () => {
    const h = await abrirNaAbaUm();
    const acesso = acessoDoPai(h);
    acesso.passarParaEditar('ajustar o modelo');
    const editar = http.expectOne('/api/equipe/acesso-atual/editar');
    expect(auth(editar)).toBe(`Bearer ${TOKEN_VER}`);
    editar.flush({ token: TOKEN_EDITAR, expira_em: EXPIRA(60), cliente_id: 2, modo: 'editar' });
    await h.navigateByUrl('/equipe/clientes/2/dois');
    await bombear(h.fixture);
    http.expectNone('/api/equipe/clientes/2/acesso');
    expect(acesso.modo()).toBe('editar');
    expect(acesso.httpContext().get(TOKEN_DO_CONTEXTO)).toBe(TOKEN_EDITAR);
    // e o que se encerra ao sair é o de editar
    await h.navigateByUrl('/fora');
    await bombear(h.fixture);
    expect(auth(http.expectOne((r) => r.method === 'DELETE'))).toBe(`Bearer ${TOKEN_EDITAR}`);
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
