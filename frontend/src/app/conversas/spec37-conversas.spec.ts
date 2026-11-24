// Spec 37 em Conversas (PESSOAL): CA37.12 ("Definir destino" no lugar de "Autorizar" quando falta o destino),
// CA37.4 (revogar a autorização pede confirmação; autorizar não) e CA37.3 (o fato digitado e ainda não
// adicionado, na aba Fatos da Memória, pede confirmação ao sair). API simulada; a confirmação é um dublê;
// só dados sintéticos.
import { ApplicationRef, Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { Route, Router, provideRouter, withComponentInputBinding, withRouterConfig } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { provideMarkdown } from 'ngx-markdown';
import { Subject } from 'rxjs';
import { Conversa, Eu, Opcoes } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { EuService } from '../core/eu.service';
import { routes } from '../app.routes';
import { Confirmacao, PerguntaConfirmacao } from '../shared/confirmacao';

@Component({ template: '<p>fora</p>' })
class Fora {}

async function semLazy(r: Route): Promise<Route> {
  const copia: Route = { ...r };
  if (r.loadComponent) {
    const c = await r.loadComponent();
    delete copia.loadComponent;
    copia.component = ((c as { default?: unknown }).default ?? c) as Route['component'];
  }
  if (r.children) copia.children = await Promise.all(r.children.map(semLazy));
  return copia;
}

const OPCOES: Opcoes = {
  modelos: [{ id: 'modelo-exemplo-a', nome: 'Modelo Exemplo A' }],
  ferramentas: [],
  tipos_destino: ['AGENTE', 'SERVICO'],
};

function conversa(extra: Partial<Conversa> = {}): Conversa {
  return {
    id: 1,
    numero_id: 1,
    numero_apelido: 'Principal',
    jid: 'jid-sintetico-1',
    apelido: 'Ana Exemplo',
    tipo_jid: 'individual',
    destino_tipo: 'AGENTE',
    destino_id: 1,
    destino_nome: 'Secretária Exemplo',
    autorizada: true,
    responder_sempre: false,
    criada_em: '2026-09-01T10:00:00',
    ultima_mensagem_em: '2026-10-12T09:30:00',
    ...extra,
  };
}

class ConfirmacaoFalsa {
  readonly perguntas: PerguntaConfirmacao[] = [];
  private readonly respostas: Subject<boolean>[] = [];
  perguntar = vi.fn((p: PerguntaConfirmacao) => {
    this.perguntas.push(p);
    const s = new Subject<boolean>();
    this.respostas.push(s);
    return s.asObservable();
  });
  responder(sim: boolean): void {
    const s = this.respostas.shift()!;
    s.next(sim);
    s.complete();
  }
}

let http: HttpTestingController;
let rotaConversas: Route;
let banco: Conversa[];
let confirmacao: ConfirmacaoFalsa;
let harness: RouterTestingHarness | undefined;

beforeAll(async () => {
  const pai = routes.find((r) => r.path === '' && r.children)!;
  rotaConversas = await semLazy(pai.children!.find((r) => r.path === 'conversas')!);
});

function servir(r: TestRequest): void {
  const u = r.request.url;
  if (u === '/api/status') return r.flush({ perfil: 'PESSOAL' });
  if (u === '/api/opcoes') return r.flush(OPCOES);
  if (u === '/api/agentes' || u === '/api/servicos') return r.flush([]);
  if (u === '/api/conversas') return r.flush(banco);
  const m = /^\/api\/conversas\/(\d+)(\/[a-z]+)?$/.exec(u);
  const achada = m ? banco.find((c) => c.id === Number(m[1])) : undefined;
  if (achada && !m![2]) return r.flush(achada);
  if (achada && m![2] === '/mensagens') return r.flush({ mensagens: [], proximo: null });
  if (achada && m![2] === '/fatos') return r.flush([]);
  if (achada && m![2] === '/perfil') return r.flush({ jid: achada.jid, conteudo_md: '', atualizado_em: null });
  r.flush({ detail: 'não encontrado' }, { status: 404, statusText: 'x' });
}

async function bombear(h?: RouterTestingHarness, voltas = 8): Promise<void> {
  const app = TestBed.inject(ApplicationRef);
  for (let i = 0; i < voltas; i++) {
    h?.detectChanges();
    app.tick();
    for (const r of http.match((x) => x.method === 'GET')) if (!r.cancelled) servir(r);
    await new Promise((r) => setTimeout(r, 0));
  }
  h?.detectChanges();
  app.tick();
}

async function abrir(u: string): Promise<RouterTestingHarness> {
  const h = await RouterTestingHarness.create();
  harness = h;
  document.body.appendChild(h.fixture.nativeElement as HTMLElement);
  void TestBed.inject(Router).navigateByUrl(u);
  await bombear(h);
  for (let i = 0; i < 50 && TestBed.inject(Router).currentNavigation(); i++) await bombear(h, 1);
  return h;
}

const raiz = (h: RouterTestingHarness) => h.fixture.nativeElement as HTMLElement;
const url = () => TestBed.inject(Router).url;
const texto = (e: Element | null | undefined) => (e?.textContent ?? '').replace(/\s+/g, ' ').trim();
const q = <T extends HTMLElement>(h: RouterTestingHarness, s: string) => raiz(h).querySelector<T>(s);
const escritas = (): TestRequest[] => http.match((r) => r.method !== 'GET');
const item = (h: RouterTestingHarness, id: number) => q(h, `li[data-conversa="${id}"]`);

function comoUsuario(permissoes: Eu['permissoes']): void {
  TestBed.inject(EuService).eu.set({
    tipo: 'usuario',
    id: 7,
    login: 'maria.e',
    nome: 'Maria',
    trocar_senha: false,
    perfil: 'PESSOAL',
    permissoes,
  } as Eu);
}

beforeEach(() => {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  confirmacao = new ConfirmacaoFalsa();
  banco = [
    conversa(),
    conversa({ id: 2, jid: 'jid-sintetico-2', apelido: null, autorizada: false, destino_tipo: null, destino_id: null, destino_nome: null }),
    conversa({ id: 3, jid: 'jid-sintetico-3', apelido: 'Grupo Teste', tipo_jid: 'grupo', autorizada: false }),
    conversa({ id: 4, jid: 'jid-sintetico-4', apelido: 'Sem destino autorizada', autorizada: true, destino_tipo: null, destino_id: null, destino_nome: null }),
  ];
  TestBed.configureTestingModule({
    providers: [
      provideMarkdown(),
      provideRouter(
        [{ path: 'login', component: Fora }, { path: 'fora', component: Fora }, rotaConversas],
        withComponentInputBinding(),
        withRouterConfig({ paramsInheritanceStrategy: 'always' }),
      ),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      { provide: Confirmacao, useValue: confirmacao },
    ],
  });
  http = TestBed.inject(HttpTestingController);
});

afterEach(() => {
  (harness?.fixture.nativeElement as HTMLElement | undefined)?.remove();
  harness = undefined;
  localStorage.clear();
  vi.restoreAllMocks();
});

describe('CA37.12 lista de Conversas: "Definir destino"', () => {
  it('CA37.12 pendente sem destino: o botão vira "Definir destino" (link para o detalhe) e não há "Autorizar"', async () => {
    const h = await abrir('/conversas');
    const acoes = item(h, 2)!.querySelector('.conversas__acoes')!;
    const link = acoes.querySelector<HTMLAnchorElement>('a[data-definir-destino]')!;
    expect(texto(link)).toBe('Definir destino');
    expect(link.getAttribute('href')).toBe('/conversas/2');
    expect(acoes.querySelector('button')).toBeNull();
    expect(texto(acoes)).not.toContain('Autorizar');
  });

  it('CA37.12 clicar em "Definir destino" abre o detalhe da conversa', async () => {
    const h = await abrir('/conversas');
    item(h, 2)!.querySelector<HTMLAnchorElement>('a[data-definir-destino]')!.click();
    await bombear(h);
    expect(url()).toBe('/conversas/2');
  });

  it('CA37.12 pendente com destino continua com "Autorizar"', async () => {
    const h = await abrir('/conversas');
    const b = item(h, 3)!.querySelector<HTMLButtonElement>('.conversas__acoes button')!;
    expect(texto(b)).toBe('Autorizar');
    expect(item(h, 3)!.querySelector('a[data-definir-destino]')).toBeNull();
  });

  it('CA37.12 conversa já autorizada (mesmo sem destino) não tem nenhum dos dois', async () => {
    const h = await abrir('/conversas');
    expect(item(h, 1)!.querySelector('.conversas__acoes')).toBeNull();
    expect(item(h, 4)!.querySelector('.conversas__acoes')).toBeNull();
  });

  it('CA37.12 na conversa aberta não aparece (quem age é o detalhe)', async () => {
    const h = await abrir('/conversas/2');
    expect(item(h, 2)!.querySelector('.conversas__acoes')).toBeNull();
  });

  it('CA37.12 quem só vê as conversas não tem "Definir destino" nem "Autorizar"', async () => {
    comoUsuario({ conversas: 'ver' });
    const h = await abrir('/conversas');
    expect(raiz(h).querySelector('.conversas__acoes')).toBeNull();
  });

  it('CA37.12 o aria-label do link diz o que ele faz, citando o jid quando não há apelido', async () => {
    const h = await abrir('/conversas');
    expect(item(h, 2)!.querySelector('a[data-definir-destino]')!.getAttribute('aria-label')).toBe('Definir destino de jid-sintetico-2');
  });
});

describe('CA37.4 detalhe da conversa: revogar a autorização', () => {
  it('CA37.4 revogar pergunta; cancelar não chama a API e a conversa continua autorizada', async () => {
    const h = await abrir('/conversas/1');
    const nao = q<HTMLButtonElement>(h, '#conversa-autorizada-nao')!;
    nao.focus();
    nao.click();
    await bombear(h);
    expect(confirmacao.perguntas).toHaveLength(1);
    expect(confirmacao.perguntas[0].titulo).toBe('Revogar autorização');
    expect(confirmacao.perguntas[0].perigo).toBe(true);
    expect(escritas()).toEqual([]);
    confirmacao.responder(false);
    await bombear(h);
    expect(escritas()).toEqual([]);
    expect(q(h, '#conversa-autorizada-sim')!.getAttribute('aria-pressed')).toBe('true');
  });

  it('CA37.4 confirmar manda autorizada=false', async () => {
    const h = await abrir('/conversas/1');
    q<HTMLButtonElement>(h, '#conversa-autorizada-nao')!.click();
    await bombear(h);
    confirmacao.responder(true);
    await bombear(h);
    const [put] = escritas();
    expect(put.request.method).toBe('PUT');
    expect(put.request.body).toEqual({ autorizada: false });
    put.flush(conversa({ autorizada: false }));
  });

  it('CA37.4 autorizar (de pendente para autorizada) não pergunta', async () => {
    const h = await abrir('/conversas/3');
    q<HTMLButtonElement>(h, '#conversa-autorizada-sim')!.click();
    await bombear(h);
    expect(confirmacao.perguntar).not.toHaveBeenCalled();
    const [put] = escritas();
    expect(put.request.body).toEqual({ autorizada: true });
    put.flush(conversa({ id: 3, autorizada: true }));
  });

  it('CA37.4 clicar em "Não" numa conversa que já está não autorizada não pergunta nem envia', async () => {
    const h = await abrir('/conversas/3');
    q<HTMLButtonElement>(h, '#conversa-autorizada-nao')!.click();
    await bombear(h);
    expect(confirmacao.perguntar).not.toHaveBeenCalled();
    expect(escritas()).toEqual([]);
  });

  it('CA37.4 trocar de conversa com a pergunta aberta e responder "sim": não revoga nenhuma das duas', async () => {
    const h = await abrir('/conversas/1');
    q<HTMLButtonElement>(h, '#conversa-autorizada-nao')!.click();
    await bombear(h);
    void TestBed.inject(Router).navigateByUrl('/conversas/4');
    await bombear(h);
    confirmacao.responder(true);
    await bombear(h);
    expect(escritas()).toEqual([]);
  });

  it('CA37.4 dois cliques em "Não" e "sim" nas duas perguntas: sai um PUT só', async () => {
    const h = await abrir('/conversas/1');
    const nao = q<HTMLButtonElement>(h, '#conversa-autorizada-nao')!;
    nao.click();
    nao.click();
    await bombear(h);
    while (confirmacao.perguntas.length > 0) {
      try {
        confirmacao.responder(true);
      } catch {
        break;
      }
      confirmacao.perguntas.pop();
    }
    await bombear(h);
    const puts = escritas().filter((r) => r.request.method === 'PUT');
    expect(puts).toHaveLength(1);
    puts[0].flush(conversa({ autorizada: false }));
  });
});

describe('CA37.3 aba Fatos da Memória: fato digitado e não adicionado', () => {
  const campo = (h: RouterTestingHarness) => q<HTMLTextAreaElement | HTMLInputElement>(h, '#novo-fato')!;

  async function digitar(h: RouterTestingHarness, valor: string): Promise<void> {
    campo(h).value = valor;
    campo(h).dispatchEvent(new Event('input'));
    await bombear(h, 2);
  }

  async function ir(h: RouterTestingHarness, caminho: string): Promise<void> {
    void TestBed.inject(Router).navigateByUrl(caminho);
    await bombear(h);
  }

  it('CA37.3 campo vazio: sair não pergunta', async () => {
    const h = await abrir('/conversas/1/memoria/fatos');
    await ir(h, '/conversas/2/memoria/fatos');
    expect(confirmacao.perguntar).not.toHaveBeenCalled();
    expect(url()).toBe('/conversas/2/memoria/fatos');
  });

  it('CA37.3 texto só com espaços não conta', async () => {
    const h = await abrir('/conversas/1/memoria/fatos');
    await digitar(h, '   \n ');
    await ir(h, '/conversas/2/memoria/fatos');
    expect(confirmacao.perguntar).not.toHaveBeenCalled();
    expect(url()).toBe('/conversas/2/memoria/fatos');
  });

  it('CA37.3 fato digitado: trocar de conversa pergunta; "Continuar editando" mantém a conversa e o texto', async () => {
    const h = await abrir('/conversas/1/memoria/fatos');
    await digitar(h, 'Prefere atendimento à tarde');
    await ir(h, '/conversas/2/memoria/fatos');
    expect(confirmacao.perguntas).toHaveLength(1);
    expect(confirmacao.perguntas[0].titulo).toBe('Descartar alterações?');
    confirmacao.responder(false);
    await bombear(h);
    expect(url()).toBe('/conversas/1/memoria/fatos');
    expect(campo(h).value).toBe('Prefere atendimento à tarde');
  });

  it('CA37.3 "Descartar e sair" deixa trocar de conversa e o campo nasce vazio', async () => {
    const h = await abrir('/conversas/1/memoria/fatos');
    await digitar(h, 'Prefere atendimento à tarde');
    await ir(h, '/conversas/2/memoria/fatos');
    confirmacao.responder(true);
    await bombear(h);
    expect(url()).toBe('/conversas/2/memoria/fatos');
    expect(campo(h).value).toBe('');
  });

  it('CA37.3 sair da aba Fatos para outra aba da Memória também pergunta', async () => {
    const h = await abrir('/conversas/1/memoria/fatos');
    await digitar(h, 'rascunho');
    await ir(h, '/conversas/1/memoria/perfil');
    expect(confirmacao.perguntar).toHaveBeenCalledTimes(1);
    expect(url()).toBe('/conversas/1/memoria/fatos');
    confirmacao.responder(false);
  });

  it('CA37.3 depois de adicionar o fato (POST ok) o campo esvazia e sair não pergunta', async () => {
    const h = await abrir('/conversas/1/memoria/fatos');
    await digitar(h, 'Gosta de café');
    const adicionar = Array.from(raiz(h).querySelectorAll<HTMLButtonElement>('button')).find((b) => texto(b) === 'Adicionar')!;
    adicionar.click();
    await bombear(h);
    const [post] = escritas();
    expect(post.request.body).toEqual({ texto: 'Gosta de café' });
    post.flush({ id: 5, texto: 'Gosta de café', criado_em: '2026-10-12T10:00:00' });
    await bombear(h);
    expect(campo(h).value).toBe('');
    await ir(h, '/conversas/2/memoria/fatos');
    expect(confirmacao.perguntar).not.toHaveBeenCalled();
    expect(url()).toBe('/conversas/2/memoria/fatos');
  });

  it('CA37.3 quem só vê a Memória (sem editar) não tem o campo e sair nunca pergunta', async () => {
    comoUsuario({ conversas: 'ver' });
    const h = await abrir('/conversas/1/memoria/fatos');
    expect(q(h, '#novo-fato')).toBeNull();
    await ir(h, '/conversas/2/memoria/fatos');
    expect(confirmacao.perguntar).not.toHaveBeenCalled();
  });

  it('CA37.3 a rota da aba Fatos usa o guard de alterações pendentes', () => {
    const memoria = JSON.stringify(
      routes
        .flatMap((r) => [r, ...(r.children ?? [])])
        .find((r) => r.path === 'conversas')
        ?.children?.map((c) => c.path) ?? [],
    );
    expect(memoria).toBeDefined();
    // procura a rota 'fatos' em qualquer nível
    const achar = (rs: Route[]): Route | undefined => {
      for (const r of rs) {
        if (r.path === 'fatos') return r;
        const d = r.children ? achar(r.children) : undefined;
        if (d) return d;
      }
      return undefined;
    };
    expect(achar(routes)?.canDeactivate?.length).toBe(1);
  });
});
