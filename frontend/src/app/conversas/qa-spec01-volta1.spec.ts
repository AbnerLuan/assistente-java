// QA da spec 01, volta 1: idDaRota só aceita inteiro positivo, o serviço não faz requisição com id
// inválido (falha como 404 "Conversa não encontrada.") e rotulo(id) cita a conversa nos avisos que
// chegam depois de o usuário ter trocado de conversa.
import { provideMarkdown } from 'ngx-markdown';
import { TestBed } from '@angular/core/testing';
import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Observable } from 'rxjs';
import { provideRouter, withComponentInputBinding, withRouterConfig } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { Conversa, Opcoes } from '../core/api';
import { Avisos } from '../shared/avisos';
import { mensagemErro } from '../shared/erro';
import { ConversasService, idDaRota } from './conversas.service';
import { ConversaPage } from './conversa.page';
import { FatosTab } from './memoria/fatos.tab';
import { MensagensTab } from './memoria/mensagens.tab';
import { PerfilTab } from './memoria/perfil.tab';
import { ResumoTab } from './memoria/resumo.tab';
import { MemoriaPage } from './memoria/memoria.page';

// eslint-disable-next-line @typescript-eslint/no-explicit-any
type Qualquer = any;

const GRUPO = '5511999990000-1600000000@g.us';
const PESSOA = '5511988887777@s.whatsapp.net';
// Spec 40, D2: sem apelido, o rótulo é o chat como a pessoa o conhece (grupo: "Grupo"; pessoa: telefone)
const NOME_GRUPO = 'Grupo';
const NOME_PESSOA = '11 98888-7777';

const OPCOES: Opcoes = {
  modelos: [{ id: 'claude-sonnet-5', nome: 'Claude Sonnet 5' }],
  ferramentas: [],
  tipos_destino: ['AGENTE', 'SERVICO'],
};

function conversa(id: number, jid: string, extra: Partial<Conversa> = {}): Conversa {
  return {
    id,
    numero_id: 1,
    numero_apelido: 'Principal',
    jid,
    apelido: null,
    tipo_jid: jid.endsWith('@g.us') ? 'grupo' : 'individual',
    destino_tipo: 'AGENTE',
    destino_id: 1,
    destino_nome: 'Assistente pessoal',
    autorizada: true,
    responder_sempre: false,
    criada_em: '2026-09-01T10:00:00',
    ultima_mensagem_em: null,
    ...extra,
  };
}

let http: HttpTestingController;

beforeEach(() => {
  localStorage.clear();
  TestBed.configureTestingModule({
    providers: [
      // Spec 24b: o Perfil renderiza com o DocsMarkdown (ngx-markdown)
      provideMarkdown(),
      provideRouter(
        [
          { path: 'conversas/:id', component: ConversaPage },
          { path: 'c/:id/mensagens', component: MensagensTab },
          { path: 'c/:id/fatos', component: FatosTab },
          { path: 'c/:id/perfil', component: PerfilTab },
          { path: 'c/:id/resumo', component: ResumoTab },
          { path: 'm/:id', component: MemoriaPage },
        ],
        withComponentInputBinding(),
        withRouterConfig({ paramsInheritanceStrategy: 'always' }),
      ),
      provideHttpClient(),
      provideHttpClientTesting(),
    ],
  });
  http = TestBed.inject(HttpTestingController);
});

afterEach(() => http.verify());

function texto(el: Element | null | undefined): string {
  return (el?.textContent ?? '').replace(/\s+/g, ' ');
}

async function estabilizar(f: { detectChanges(): void; whenStable(): Promise<unknown> }) {
  f.detectChanges();
  await f.whenStable();
  f.detectChanges();
}

// Responde o que estiver pendente; devolve as URLs de /api/conversas/... que saíram.
function drenar(): string[] {
  const conversas: string[] = [];
  for (const r of http.match(() => true)) {
    const url = r.request.urlWithParams;
    if (r.request.url.startsWith('/api/conversas/')) {
      conversas.push(url);
      r.flush({ detail: 'x' }, { status: 404, statusText: 'Not Found' });
    } else if (r.request.url === '/api/opcoes') {
      r.flush(OPCOES);
    } else {
      r.flush([]);
    }
  }
  return conversas;
}

describe('idDaRota: só inteiro positivo seguro', () => {
  it.each([
    ['7', 7],
    [7, 7],
    ['007', 7],
    ['1', 1],
    [String(Number.MAX_SAFE_INTEGER), Number.MAX_SAFE_INTEGER],
  ])('aceita %j', (valor, esperado) => {
    expect(idDaRota(valor)).toBe(esperado);
  });

  it.each([
    '0',
    '00',
    '-0',
    '-1',
    '+7',
    '1e3',
    '7abc',
    'abc7',
    '7.0',
    '1.5',
    '0x7',
    '0b1',
    '７',
    '９',
    '٧',
    '७',
    '',
    '   ',
    '7 7',
    '%37',
    'NaN',
    'Infinity',
    String(Number.MAX_SAFE_INTEGER + 1),
    '9007199254740993',
    '99999999999999999999999',
    '1'.repeat(400),
    GRUPO,
    PESSOA,
    '7@s.whatsapp.net',
  ])('recusa a string %j', (valor) => {
    expect(idDaRota(valor)).toBeNaN();
  });

  it.each([
    0,
    -0,
    -1,
    1.5,
    NaN,
    Infinity,
    -Infinity,
    1e21,
    Number.MAX_SAFE_INTEGER + 1,
    null,
    undefined,
    true,
    false,
    {},
    [7],
    ['7'],
    { toString: () => '7' },
  ])('recusa o valor não string %p', (valor) => {
    expect(idDaRota(valor)).toBeNaN();
  });

  it.each([' 7', '7 ', '\t7\n', ' 7'])(
    'espaço em volta (%j): ou vira 7 ou NaN, nunca outro número',
    (valor) => {
      const id = idDaRota(valor);
      expect(Number.isNaN(id) || id === 7).toBe(true);
    },
  );
});

describe('ConversasService: id inválido não vira requisição', () => {
  const INVALIDOS: number[] = [NaN, 0, -1, -0, 1.5, Infinity, -Infinity, Number.MAX_SAFE_INTEGER + 1];

  const CHAMADAS: [string, (s: ConversasService, id: number) => Observable<unknown>][] = [
    ['obter', (s, id) => s.obter(id)],
    ['alterar', (s, id) => s.alterar(id, { apelido: 'x' })],
    ['trocarDestino', (s, id) => s.trocarDestino(id, 'AGENTE', 1)],
    ['excluir', (s, id) => s.excluir(id)],
    ['limparHistorico', (s, id) => s.limparHistorico(id)],
    ['mensagens', (s, id) => s.mensagens(id, null)],
    ['mensagens antes_de', (s, id) => s.mensagens(id, 10, 5)],
    ['fatos', (s, id) => s.fatos(id)],
    ['adicionarFato', (s, id) => s.adicionarFato(id, 'x')],
    ['removerFato', (s, id) => s.removerFato(id, 3)],
    ['perfil', (s, id) => s.perfil(id)],
    ['salvarPerfil', (s, id) => s.salvarPerfil(id, '# x')],
    ['resumo', (s, id) => s.resumo(id)],
    ['salvarResumo', (s, id) => s.salvarResumo(id, 'x')],
    ['apagarResumo', (s, id) => s.apagarResumo(id)],
  ];

  for (const [nome, chamar] of CHAMADAS) {
    it.each(INVALIDOS)(`${nome}(%p): falha com 404 "Conversa não encontrada." sem requisição`, (id) => {
      const s = TestBed.inject(ConversasService);
      let erro: unknown = null;
      let proximo = false;
      chamar(s, id).subscribe({ next: () => (proximo = true), error: (e: unknown) => (erro = e) });
      expect(proximo).toBe(false);
      expect(erro).toBeInstanceOf(HttpErrorResponse);
      expect((erro as HttpErrorResponse).status).toBe(404);
      expect(mensagemErro(erro, 'padrão')).toBe('Conversa não encontrada.');
      http.expectNone(() => true);
    });
  }

  it('excluir com id inválido não mexe na lista (nem tira conversas com id NaN)', () => {
    const s = TestBed.inject(ConversasService);
    const lista = [conversa(5, PESSOA), conversa(7, GRUPO)];
    s.lista.set(lista);
    s.excluir(NaN).subscribe({ error: () => undefined });
    s.excluir(0).subscribe({ error: () => undefined });
    expect(s.lista()).toEqual(lista);
  });

  it('o erro é emitido de novo a cada inscrição (não é um erro único compartilhado)', () => {
    const s = TestBed.inject(ConversasService);
    const obs = s.fatos(NaN);
    const erros: unknown[] = [];
    obs.subscribe({ error: (e: unknown) => erros.push(e) });
    obs.subscribe({ error: (e: unknown) => erros.push(e) });
    expect(erros.length).toBe(2);
  });

  it('o maior inteiro seguro ainda vira requisição', () => {
    const s = TestBed.inject(ConversasService);
    s.obter(Number.MAX_SAFE_INTEGER).subscribe({ error: () => undefined });
    http.expectOne(`/api/conversas/${Number.MAX_SAFE_INTEGER}`).flush(null);
  });
});

describe('ConversasService.rotulo', () => {
  it('conversa nunca carregada: "Conversa <id>"', () => {
    const s = TestBed.inject(ConversasService);
    expect(s.rotulo(42)).toBe('Conversa 42');
  });

  it('obter que falhou não registra nada', () => {
    const s = TestBed.inject(ConversasService);
    s.obter(42).subscribe({ error: () => undefined });
    http.expectOne('/api/conversas/42').flush({ detail: 'x' }, { status: 500, statusText: 'x' });
    expect(s.rotulo(42)).toBe('Conversa 42');
  });

  it('obter que devolveu null não quebra', () => {
    const s = TestBed.inject(ConversasService);
    s.obter(42).subscribe({ error: () => undefined });
    expect(() => http.expectOne('/api/conversas/42').flush(null)).not.toThrow();
    expect(s.rotulo(42)).toBe('Conversa 42');
  });

  it('depois de obter, mesmo sem a lista: o nome do chat', () => {
    const s = TestBed.inject(ConversasService);
    s.obter(42).subscribe();
    http.expectOne('/api/conversas/42').flush(conversa(42, GRUPO));
    expect(s.lista()).toEqual([]);
    expect(s.rotulo(42)).toBe(NOME_GRUPO);
    expect(s.rotulo(43)).toBe('Conversa 43');
  });

  it('mesmo jid em dois números: cada id tem o seu rótulo, e o de um não vaza para o outro', () => {
    const s = TestBed.inject(ConversasService);
    s.lista.set([conversa(5, PESSOA, { numero_id: 1 })]);
    expect(s.rotulo(5)).toBe(NOME_PESSOA);
    expect(s.rotulo(50)).toBe('Conversa 50');
  });

  it('depois de criar e de excluir: continua citando o chat', () => {
    const s = TestBed.inject(ConversasService);
    s.criar({ jid: PESSOA } as Qualquer).subscribe();
    http.expectOne('/api/conversas').flush(conversa(9, PESSOA), { status: 201, statusText: 'Created' });
    expect(s.rotulo(9)).toBe(NOME_PESSOA);
    s.excluir(9).subscribe();
    http.expectOne('/api/conversas/9').flush(null);
    expect(s.lista().some((c) => c.id === 9)).toBe(false);
    expect(s.rotulo(9)).toBe(NOME_PESSOA);
  });

  it('jid de grupo com unicode/RTL vira "Grupo" no rótulo (o jid cru não aparece)', () => {
    const s = TestBed.inject(ConversasService);
    const jid = 'مرحبا-😀@g.us';
    s.lista.set([conversa(3, jid)]);
    expect(s.rotulo(3)).toBe(NOME_GRUPO);
  });
});

const IDS_RUINS = [
  '0',
  '-1',
  '1e3',
  '7abc',
  '%EF%BC%99', // ９ fullwidth
  '99999999999999999999',
  encodeURIComponent(GRUPO),
  GRUPO,
];

describe('ConversaPage com id de rota inválido', () => {
  it.each(IDS_RUINS)('/conversas/%s mostra "Conversa não encontrada." sem chamar a API da conversa', async (id) => {
    const h = await RouterTestingHarness.create();
    await h.navigateByUrl(`/conversas/${id}`);
    await estabilizar(h.fixture);
    const urls = drenar();
    await estabilizar(h.fixture);
    urls.push(...drenar());
    expect(urls).toEqual([]);
    expect(texto(h.routeNativeElement)).toContain('Conversa não encontrada.');
  });

  it('de uma conversa válida para uma inválida: a tela da válida some e aparece o erro', async () => {
    const h = await RouterTestingHarness.create();
    await h.navigateByUrl('/conversas/7');
    await estabilizar(h.fixture);
    for (const r of http.match(() => true)) {
      if (r.request.url === '/api/conversas/7') r.flush(conversa(7, GRUPO, { apelido: 'Família' }));
      else if (r.request.url === '/api/opcoes') r.flush(OPCOES);
      else r.flush([]);
    }
    await estabilizar(h.fixture);
    expect(texto(h.routeNativeElement)).toContain('Família');
    await h.navigateByUrl('/conversas/0');
    await estabilizar(h.fixture);
    expect(drenar()).toEqual([]);
    await estabilizar(h.fixture);
    const t = texto(h.routeNativeElement);
    expect(t).toContain('Conversa não encontrada.');
    expect(t).not.toContain('Família');
  });
});

describe('Abas da memória com id de rota inválido', () => {
  const ABAS = ['mensagens', 'fatos', 'perfil', 'resumo'];
  const IDS = ['0', '-1', '1e3', '%EF%BC%99', 'abc'];
  it.each(ABAS.flatMap((aba) => IDS.map((id) => [aba, id])))(
    'aba %s com id %s: mostra "Conversa não encontrada." e não chama a API',
    async (aba, id) => {
      const h = await RouterTestingHarness.create();
      await h.navigateByUrl(`/c/${id}/${aba}`);
      await estabilizar(h.fixture);
      expect(drenar()).toEqual([]);
      await estabilizar(h.fixture);
      const t = texto(h.routeNativeElement);
      expect(t).toContain('Conversa não encontrada.');
      // Nada de oferecer edição de uma conversa que não existe
      expect(t).not.toContain('Escrever perfil');
      expect(t).not.toContain('Perfil vazio');
    },
  );

  it('título da Memória com id inválido: "conversa não encontrada", sem requisição', async () => {
    const h = await RouterTestingHarness.create();
    await h.navigateByUrl('/m/0');
    await estabilizar(h.fixture);
    expect(drenar()).toEqual([]);
    await estabilizar(h.fixture);
    expect(texto(h.routeNativeElement)).toContain('conversa não encontrada');
  });
});

describe('Aviso de ação que volta depois de trocar de conversa cita a conversa (rotulo)', () => {
  function ultimoAviso(): string | undefined {
    return TestBed.inject(Avisos).lista().at(-1)?.mensagem;
  }

  it('perfil: salvar em 7, ir para 8, o erro de 7 (com detail) diz que era da conversa 7', async () => {
    const h = await RouterTestingHarness.create();
    await h.navigateByUrl('/c/7/perfil');
    await estabilizar(h.fixture);
    http.expectOne('/api/conversas/7/perfil').flush({ conteudo_md: '', atualizado_em: null });
    await estabilizar(h.fixture);
    const c = h.routeDebugElement!.componentInstance as Qualquer;
    c.editar();
    c.rascunho.set('# novo');
    c.salvar();
    const put = http.expectOne((r) => r.method === 'PUT' && r.url === '/api/conversas/7/perfil');
    await h.navigateByUrl('/c/8/perfil');
    await estabilizar(h.fixture);
    http.expectOne('/api/conversas/8/perfil').flush({ conteudo_md: 'oito', atualizado_em: null });
    put.flush({ detail: 'conteudo_md: muito grande' }, { status: 422, statusText: 'x' });
    await estabilizar(h.fixture);
    expect(ultimoAviso()).toContain('Conversa 7');
  });

  it('perfil: o sucesso de 7 depois de ir para 8 cita o jid se a conversa foi vista', async () => {
    const s = TestBed.inject(ConversasService);
    s.obter(7).subscribe();
    http.expectOne('/api/conversas/7').flush(conversa(7, GRUPO));
    const h = await RouterTestingHarness.create();
    await h.navigateByUrl('/c/7/perfil');
    await estabilizar(h.fixture);
    http.expectOne('/api/conversas/7/perfil').flush({ conteudo_md: '', atualizado_em: null });
    await estabilizar(h.fixture);
    const c = h.routeDebugElement!.componentInstance as Qualquer;
    c.editar();
    c.rascunho.set('# novo');
    c.salvar();
    const put = http.expectOne((r) => r.method === 'PUT' && r.url === '/api/conversas/7/perfil');
    await h.navigateByUrl('/c/8/perfil');
    await estabilizar(h.fixture);
    http.expectOne('/api/conversas/8/perfil').flush({ conteudo_md: 'oito', atualizado_em: null });
    put.flush({ conteudo_md: '# novo', atualizado_em: null });
    await estabilizar(h.fixture);
    expect(ultimoAviso()).toBe(`${NOME_GRUPO}: Perfil salvo.`);
  });

  it('fatos: adicionar em 7, ir para 8, o erro de 7 (com detail) diz que era da conversa 7', async () => {
    const h = await RouterTestingHarness.create();
    await h.navigateByUrl('/c/7/fatos');
    await estabilizar(h.fixture);
    http.expectOne('/api/conversas/7/fatos').flush([]);
    await estabilizar(h.fixture);
    const c = h.routeDebugElement!.componentInstance as Qualquer;
    c.texto.set('mora em Recife');
    c.adicionar();
    const post = http.expectOne((r) => r.method === 'POST' && r.url === '/api/conversas/7/fatos');
    await h.navigateByUrl('/c/8/fatos');
    await estabilizar(h.fixture);
    http.expectOne('/api/conversas/8/fatos').flush([]);
    post.flush({ detail: 'Fato repetido.' }, { status: 409, statusText: 'x' });
    await estabilizar(h.fixture);
    expect(ultimoAviso()).toContain('Conversa 7');
  });
});
