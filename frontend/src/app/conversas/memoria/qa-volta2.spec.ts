// QA volta 2 da spec 01: avisos com prefixo da conversa (mesmo com detail) em perfil, resumo,
// fatos e detalhe da conversa; sucesso x erro; conversa atual sem prefixo (inclusive ao voltar
// para ela antes de a resposta chegar); id inválido da rota (NaN) em todas as abas; troca rápida
// de conversa com respostas fora de ordem. API sempre simulada (HttpTestingController).
import { provideMarkdown } from 'ngx-markdown';
import { Component, Type, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { HttpErrorResponse, provideHttpClient, withInterceptors } from '@angular/common/http';
import {
  HttpTestingController,
  TestRequest,
  provideHttpClientTesting,
} from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { provideSpartanHlm } from '@spartan-ng/helm/utils';
import { of } from 'rxjs';
import { Conversa, Status } from '../../core/api';
import { authInterceptor } from '../../core/auth.interceptor';
import { StatusService } from '../../core/status.service';
import { Avisos } from '../../shared/avisos';
import { Confirmacao } from '../../shared/confirmacao';
import { ConversasService } from '../conversas.service';
import { ConversaPage } from '../conversa.page';
import { FatosTab } from './fatos.tab';
import { MensagensTab } from './mensagens.tab';
import { PerfilTab } from './perfil.tab';
import { ResumoTab } from './resumo.tab';

// Spec 24b: os diálogos são <dialog> nativos (Confirmacao e JanelaModal). O jsdom não
// implementa showModal/close: substituídos no protótipo em cada teste e restaurados depois.
const dialogoOriginal = {
  showModal: Object.getOwnPropertyDescriptor(HTMLDialogElement.prototype, 'showModal'),
  close: Object.getOwnPropertyDescriptor(HTMLDialogElement.prototype, 'close'),
};
beforeEach(() => {
  Object.defineProperty(HTMLDialogElement.prototype, 'showModal', {
    configurable: true,
    writable: true,
    value(this: HTMLDialogElement) {
      this.setAttribute('open', '');
    },
  });
  Object.defineProperty(HTMLDialogElement.prototype, 'close', {
    configurable: true,
    writable: true,
    value(this: HTMLDialogElement) {
      this.removeAttribute('open');
    },
  });
});
afterEach(() => {
  document.querySelectorAll('app-dialogo-confirmacao, app-janela-modal').forEach((d) => d.remove());
  const proto = HTMLDialogElement.prototype as unknown as Record<string, unknown>;
  for (const nome of ['showModal', 'close'] as const) {
    const original = dialogoOriginal[nome];
    if (original) Object.defineProperty(HTMLDialogElement.prototype, nome, original);
    else delete proto[nome];
  }
});

@Component({ template: 'fora' })
class Fora {}

const JID_A = '5511999990000-1600000000@g.us';
const JID_B = '5511988887777@s.whatsapp.net';
const A = 7;
const B = 5;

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

class StatusFalso {
  readonly status = signal<Status | null>(null);
  readonly erro = signal(false);
  atualizar(): void {
    /* nada */
  }
}

function texto(el: Element | null | undefined): string {
  return (el?.textContent ?? '').replace(/\s+/g, ' ').trim();
}

let http: HttpTestingController;
let avisos: Avisos;

function mensagensAvisos(): string[] {
  return avisos.lista().map((a) => `${a.tipo}|${a.mensagem}`);
}

function erroHttp(r: TestRequest, status: number, detail: unknown): void {
  r.flush(detail === undefined ? null : { detail }, { status, statusText: 'x' });
}

beforeEach(() => {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [
      // Spec 24b: o Perfil renderiza com o DocsMarkdown (ngx-markdown)
      provideMarkdown(),
      provideRouter([{ path: 'login', component: Fora }, { path: 'conversas', component: Fora }]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      provideSpartanHlm(),
      { provide: StatusService, useValue: new StatusFalso() },
      { provide: Confirmacao, useValue: { perguntar: () => of(true) } },
      // Spec 24b: as telas confirmam com o diálogo do design system
    ],
  });
  http = TestBed.inject(HttpTestingController);
  avisos = TestBed.inject(Avisos);
  // rotulo() cita o jid quando a conversa é conhecida.
  TestBed.inject(ConversasService).lista.set([conversa(A, JID_A), conversa(B, JID_B)]);
});

afterEach(() => {
  localStorage.clear();
});

async function estabilizar<T>(f: ComponentFixture<T>): Promise<void> {
  for (let i = 0; i < 4; i++) {
    f.detectChanges();
    await f.whenStable();
    await new Promise((r) => setTimeout(r, 0));
  }
  f.detectChanges();
}

async function criar<T>(tipo: Type<T>, id: unknown): Promise<ComponentFixture<T>> {
  const f = TestBed.createComponent(tipo);
  f.componentRef.setInput('id', id);
  await estabilizar(f);
  return f;
}

async function trocar<T>(f: ComponentFixture<T>, id: unknown): Promise<void> {
  f.componentRef.setInput('id', id);
  await estabilizar(f);
}

function botao(onde: ParentNode, rotulo: string): HTMLButtonElement | undefined {
  return Array.from(onde.querySelectorAll<HTMLButtonElement>('button')).find(
    (b) => texto(b) === rotulo,
  );
}

async function clicar<T>(f: ComponentFixture<T>, b: HTMLButtonElement | undefined): Promise<void> {
  if (!b) throw new Error('botão não encontrado');
  b.click();
  await estabilizar(f);
}

function perfil(id: number, md: string) {
  return { conversa_id: id, conteudo_md: md, atualizado_em: null };
}

// -------------------------------------------------------------------------------------------
describe('QA volta 2: Avisos.erro(erro, padrao, conversa)', () => {
  it('prefixa o detail da API com a conversa', () => {
    const e = new HttpErrorResponse({ status: 409, error: { detail: 'Sem destino' } });
    avisos.erro(e, 'padrão', JID_A);
    expect(mensagensAvisos()).toEqual([`erro|${JID_A}: Sem destino`]);
  });

  it('prefixa o padrão (com HTTP status) quando não há detail', () => {
    avisos.erro(new HttpErrorResponse({ status: 500, error: null }), 'Falhou.', 'X');
    expect(mensagensAvisos()).toEqual(['erro|X: Falhou. (HTTP 500)']);
  });

  it('conversa undefined ou vazia não prefixa nem deixa ": " solto', () => {
    const e = new HttpErrorResponse({ status: 400, error: { detail: 'ruim' } });
    avisos.erro(e, 'p', undefined);
    avisos.erro(e, 'p', '');
    expect(mensagensAvisos()).toEqual(['erro|ruim', 'erro|ruim']);
  });

  it('sem conexão (status 0) também leva o prefixo', () => {
    avisos.erro(new HttpErrorResponse({ status: 0 }), 'p', JID_B);
    expect(mensagensAvisos()).toEqual([`erro|${JID_B}: Sem conexão com o servidor.`]);
  });
});

// -------------------------------------------------------------------------------------------
describe('QA volta 2: id inválido (NaN) em todas as abas', () => {
  const invalidos: unknown[] = ['abc', JID_A, '0', '-1', '1.5', '', '1e3', 'NaN'];

  for (const id of invalidos) {
    it(`perfil com id ${JSON.stringify(id)}: erro na tela, sem requisição, sem "Perfil vazio"`, async () => {
      const f = await criar(PerfilTab, id);
      http.expectNone(() => true);
      const el = f.nativeElement as HTMLElement;
      expect(texto(el.querySelector('[role="alert"]'))).toContain('Conversa não encontrada');
      expect(texto(el)).not.toContain('Nada sobre a pessoa ainda');
      expect(botao(el, 'Escrever perfil')).toBeUndefined();
    });
  }

  it('resumo com id inválido: erro na tela, sem "Ainda não há resumo"', async () => {
    const f = await criar(ResumoTab, 'abc');
    http.expectNone(() => true);
    const el = f.nativeElement as HTMLElement;
    expect(texto(el.querySelector('[role="alert"]'))).toContain('Conversa não encontrada');
    expect(texto(el)).not.toContain('Ainda não há resumo');
  });

  it('fatos com id inválido: erro na tela, sem "Nenhum fato"', async () => {
    const f = await criar(FatosTab, 'abc');
    http.expectNone(() => true);
    const el = f.nativeElement as HTMLElement;
    expect(texto(el.querySelector('[role="alert"]'))).toContain('Conversa não encontrada');
    expect(texto(el)).not.toContain('Nenhum fato guardado');
  });

  it('mensagens com id inválido: erro na tela, sem lista vazia', async () => {
    const f = await criar(MensagensTab, 'abc');
    http.expectNone(() => true);
    const el = f.nativeElement as HTMLElement;
    expect(texto(el.querySelector('[role="alert"]'))).toContain('Conversa não encontrada');
  });

  it('detalhe da conversa com id inválido: erro na tela, sem GET /api/conversas/NaN', async () => {
    const f = await criar(ConversaPage, 'abc');
    expect(http.match((r) => /\/api\/conversas\/NaN/.test(r.url)).length).toBe(0);
    const el = f.nativeElement as HTMLElement;
    expect(texto(el.querySelector('[role="alert"]'))).toContain('Conversa não encontrada');
  });

  it('fatos com id inválido: adicionar avisa sem prefixo "Conversa NaN"', async () => {
    const f = await criar(FatosTab, 'abc');
    const el = f.nativeElement as HTMLElement;
    const campo = el.querySelector<HTMLInputElement>('#novo-fato')!;
    campo.value = 'algo';
    campo.dispatchEvent(new Event('input'));
    await estabilizar(f);
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    await estabilizar(f);
    http.expectNone(() => true);
    expect(mensagensAvisos().join('\n')).not.toContain('NaN');
    expect(mensagensAvisos()).toEqual(['erro|Conversa não encontrada.']);
  });

  it('perfil: válido -> inválido -> válido volta a carregar e cancela a anterior', async () => {
    const f = await criar(PerfilTab, A);
    const r1 = http.expectOne(`/api/conversas/${A}/perfil`);
    await trocar(f, 'abc');
    expect(r1.cancelled).toBe(true);
    expect(texto((f.nativeElement as HTMLElement).querySelector('[role="alert"]'))).toContain(
      'Conversa não encontrada',
    );
    await trocar(f, B);
    http.expectOne(`/api/conversas/${B}/perfil`).flush(perfil(B, '# Perfil de b'));
    await estabilizar(f);
    const el = f.nativeElement as HTMLElement;
    expect(el.querySelector('[role="alert"]')).toBeNull();
    expect(texto(el)).toContain('Perfil de b');
  });
});

// -------------------------------------------------------------------------------------------
describe('QA volta 2: perfil, avisos e troca de conversa', () => {
  async function abrirEditando(md = '# a'): Promise<ComponentFixture<PerfilTab>> {
    const f = await criar(PerfilTab, A);
    http.expectOne(`/api/conversas/${A}/perfil`).flush(perfil(A, md));
    await estabilizar(f);
    await clicar(f, botao(f.nativeElement, 'Editar'));
    const ta = (f.nativeElement as HTMLElement).querySelector<HTMLTextAreaElement>('#perfil-md')!;
    ta.value = 'novo texto de a';
    ta.dispatchEvent(new Event('input'));
    await estabilizar(f);
    await clicar(f, botao(f.nativeElement, 'Salvar'));
    return f;
  }

  it('erro ao salvar na conversa atual: só o detail, sem prefixo, e o editor continua', async () => {
    const f = await abrirEditando();
    erroHttp(http.expectOne((r) => r.method === 'PUT'), 500, 'disco cheio');
    await estabilizar(f);
    expect(mensagensAvisos()).toEqual(['erro|disco cheio']);
    expect((f.nativeElement as HTMLElement).querySelector('#perfil-md')).not.toBeNull();
  });

  it('erro ao salvar depois de ir para B: prefixo com o jid de A mesmo havendo detail', async () => {
    const f = await abrirEditando();
    const put = http.expectOne((r) => r.method === 'PUT');
    await trocar(f, B);
    http.expectOne(`/api/conversas/${B}/perfil`).flush(perfil(B, '# Perfil de b'));
    await estabilizar(f);
    erroHttp(put, 422, 'conteudo_md grande demais');
    await estabilizar(f);
    expect(mensagensAvisos()).toEqual([`erro|Grupo: conteudo_md grande demais`]);
    expect(texto(f.nativeElement)).toContain('Perfil de b');
  });

  it('sucesso ao salvar depois de ir para B: prefixo e a tela de B não muda', async () => {
    const f = await abrirEditando();
    const put = http.expectOne((r) => r.method === 'PUT');
    await trocar(f, B);
    http.expectOne(`/api/conversas/${B}/perfil`).flush(perfil(B, '# Perfil de b'));
    await estabilizar(f);
    put.flush(perfil(A, 'novo texto de a'));
    await estabilizar(f);
    expect(mensagensAvisos()).toEqual([`sucesso|Grupo: Perfil salvo.`]);
    expect(texto(f.nativeElement)).toContain('Perfil de b');
    expect(texto(f.nativeElement)).not.toContain('novo texto de a');
  });

  it('sucesso ao salvar depois de sair e voltar para A: sem prefixo (é a conversa atual)', async () => {
    const f = await abrirEditando();
    const put = http.expectOne((r) => r.method === 'PUT');
    await trocar(f, B);
    await trocar(f, A);
    http.expectOne(`/api/conversas/${A}/perfil`).flush(perfil(A, '# a'));
    await estabilizar(f);
    put.flush(perfil(A, 'novo texto de a'));
    await estabilizar(f);
    expect(mensagensAvisos()).toEqual(['sucesso|Perfil salvo.']);
  });

  it('erro ao salvar depois de sair e voltar para A: sem prefixo (é a conversa atual)', async () => {
    const f = await abrirEditando();
    const put = http.expectOne((r) => r.method === 'PUT');
    await trocar(f, B);
    await trocar(f, A);
    http.expectOne(`/api/conversas/${A}/perfil`).flush(perfil(A, '# a'));
    await estabilizar(f);
    erroHttp(put, 500, 'disco cheio');
    await estabilizar(f);
    // Coerente com o sucesso no mesmo cenário (que sai sem prefixo) e com a aba Fatos.
    expect(mensagensAvisos()).toEqual(['erro|disco cheio']);
  });

  it('A -> B -> A rápido: só a última carga aparece; as anteriores são canceladas', async () => {
    const f = await criar(PerfilTab, A);
    const r1 = http.expectOne(`/api/conversas/${A}/perfil`);
    await trocar(f, B);
    const r2 = http.expectOne(`/api/conversas/${B}/perfil`);
    await trocar(f, A);
    const r3 = http.expectOne(`/api/conversas/${A}/perfil`);
    expect(r1.cancelled).toBe(true);
    expect(r2.cancelled).toBe(true);
    r3.flush(perfil(A, '# Perfil novo de a'));
    await estabilizar(f);
    expect(texto(f.nativeElement)).toContain('Perfil novo de a');
    expect(mensagensAvisos()).toEqual([]);
  });

  it('404 na carga de B depois de A carregado: erro de B, nada de A na tela', async () => {
    const f = await criar(PerfilTab, A);
    http.expectOne(`/api/conversas/${A}/perfil`).flush(perfil(A, '# Perfil de a'));
    await trocar(f, B);
    erroHttp(http.expectOne(`/api/conversas/${B}/perfil`), 404, 'Conversa não encontrada');
    await estabilizar(f);
    const el = f.nativeElement as HTMLElement;
    expect(texto(el.querySelector('[role="alert"]'))).toContain('Conversa não encontrada');
    expect(texto(el)).not.toContain('Perfil de a');
    expect(texto(el)).not.toContain('Nada sobre a pessoa ainda');
  });

  it('perfil 200 com conteudo_md vazio e sem jid (só conversa_id) mostra "Nada sobre a pessoa ainda"', async () => {
    const f = await criar(PerfilTab, A);
    http.expectOne(`/api/conversas/${A}/perfil`).flush({ conteudo_md: '', atualizado_em: null });
    await estabilizar(f);
    expect(texto(f.nativeElement)).toContain('Nada sobre a pessoa ainda');
    expect((f.nativeElement as HTMLElement).querySelector('[role="alert"]')).toBeNull();
  });
});

// -------------------------------------------------------------------------------------------
describe('QA volta 2: resumo, avisos e troca de conversa', () => {
  async function abrir(resumo = 'resumo de a'): Promise<ComponentFixture<ResumoTab>> {
    const f = await criar(ResumoTab, A);
    http
      .expectOne(`/api/conversas/${A}/resumo`)
      .flush({ conversa_id: A, resumo, atualizado_em: null });
    await estabilizar(f);
    return f;
  }

  async function salvarNovo(f: ComponentFixture<ResumoTab>): Promise<TestRequest> {
    await clicar(f, botao(f.nativeElement, 'Editar'));
    const ta = (f.nativeElement as HTMLElement).querySelector<HTMLTextAreaElement>('#resumo-texto')!;
    ta.value = 'resumo novo';
    ta.dispatchEvent(new Event('input'));
    await estabilizar(f);
    await clicar(f, botao(f.nativeElement, 'Salvar'));
    return http.expectOne((r) => r.method === 'PUT');
  }

  async function irParaBeVoltar(f: ComponentFixture<ResumoTab>, voltar: boolean): Promise<void> {
    await trocar(f, B);
    if (!voltar) {
      http
        .expectOne(`/api/conversas/${B}/resumo`)
        .flush({ conversa_id: B, resumo: 'resumo de b', atualizado_em: null });
      await estabilizar(f);
      return;
    }
    await trocar(f, A);
    http
      .expectOne(`/api/conversas/${A}/resumo`)
      .flush({ conversa_id: A, resumo: 'resumo de a', atualizado_em: null });
    await estabilizar(f);
  }

  it('salvar com erro na conversa atual: sem prefixo', async () => {
    const f = await abrir();
    erroHttp(await salvarNovo(f), 422, 'resumo: muito longo');
    await estabilizar(f);
    expect(mensagensAvisos()).toEqual(['erro|resumo: muito longo']);
  });

  it('salvar com erro depois de ir para B: prefixo com o jid de A e o detail', async () => {
    const f = await abrir();
    const put = await salvarNovo(f);
    await irParaBeVoltar(f, false);
    erroHttp(put, 500, 'banco travado');
    await estabilizar(f);
    expect(mensagensAvisos()).toEqual([`erro|Grupo: banco travado`]);
    expect(texto(f.nativeElement)).toContain('resumo de b');
  });

  it('salvar com sucesso depois de ir para B: prefixo', async () => {
    const f = await abrir();
    const put = await salvarNovo(f);
    await irParaBeVoltar(f, false);
    put.flush({ conversa_id: A, resumo: 'resumo novo', atualizado_em: null });
    await estabilizar(f);
    expect(mensagensAvisos()).toEqual([`sucesso|Grupo: Resumo salvo.`]);
    expect(texto(f.nativeElement)).not.toContain('resumo novo');
  });

  it('salvar com sucesso depois de sair e voltar para A: sem prefixo', async () => {
    const f = await abrir();
    const put = await salvarNovo(f);
    await irParaBeVoltar(f, true);
    put.flush({ conversa_id: A, resumo: 'resumo novo', atualizado_em: null });
    await estabilizar(f);
    expect(mensagensAvisos()).toEqual(['sucesso|Resumo salvo.']);
  });

  it('salvar com erro depois de sair e voltar para A: sem prefixo (coerente com o sucesso)', async () => {
    const f = await abrir();
    const put = await salvarNovo(f);
    await irParaBeVoltar(f, true);
    erroHttp(put, 500, 'banco travado');
    await estabilizar(f);
    expect(mensagensAvisos()).toEqual(['erro|banco travado']);
  });

  it('apagar com erro na conversa atual: sem prefixo; depois de ir para B: com prefixo', async () => {
    const f = await abrir();
    await clicar(f, botao(f.nativeElement, 'Apagar'));
    erroHttp(http.expectOne((r) => r.method === 'DELETE'), 500, 'falhou');
    await estabilizar(f);
    expect(mensagensAvisos()).toEqual(['erro|falhou']);

    await clicar(f, botao(f.nativeElement, 'Apagar'));
    const del = http.expectOne((r) => r.method === 'DELETE');
    await irParaBeVoltar(f, false);
    erroHttp(del, 409, 'ocupado');
    await estabilizar(f);
    expect(mensagensAvisos()).toEqual(['erro|falhou', `erro|Grupo: ocupado`]);
    expect(texto(f.nativeElement)).toContain('resumo de b');
  });

  it('apagar com sucesso depois de ir para B: prefixo e o resumo de B continua na tela', async () => {
    const f = await abrir();
    await clicar(f, botao(f.nativeElement, 'Apagar'));
    const del = http.expectOne((r) => r.method === 'DELETE');
    await irParaBeVoltar(f, false);
    del.flush(null, { status: 204, statusText: 'No Content' });
    await estabilizar(f);
    expect(mensagensAvisos()).toEqual([`sucesso|Grupo: Resumo apagado.`]);
    expect(texto(f.nativeElement)).toContain('resumo de b');
  });

  it('apagar com sucesso depois de sair e voltar para A: sem prefixo (como o salvar)', async () => {
    const f = await abrir();
    await clicar(f, botao(f.nativeElement, 'Apagar'));
    const del = http.expectOne((r) => r.method === 'DELETE');
    await irParaBeVoltar(f, true);
    del.flush(null, { status: 204, statusText: 'No Content' });
    await estabilizar(f);
    expect(mensagensAvisos()).toEqual(['sucesso|Resumo apagado.']);
  });

  it('carga de A chega depois de ir para B: cancelada, B na tela', async () => {
    const f = await criar(ResumoTab, A);
    const ra = http.expectOne(`/api/conversas/${A}/resumo`);
    await trocar(f, B);
    expect(ra.cancelled).toBe(true);
    http
      .expectOne(`/api/conversas/${B}/resumo`)
      .flush({ conversa_id: B, resumo: 'resumo de b', atualizado_em: null });
    await estabilizar(f);
    expect(texto(f.nativeElement)).toContain('resumo de b');
  });
});

// -------------------------------------------------------------------------------------------
describe('QA volta 2: fatos, avisos e troca de conversa', () => {
  const fatoA = { id: 10, conversa_id: A, texto: 'gosta de café', origem: 'manual', criado_em: '2026-09-10T10:00:00' };

  async function abrir(): Promise<ComponentFixture<FatosTab>> {
    const f = await criar(FatosTab, A);
    http.expectOne(`/api/conversas/${A}/fatos`).flush([fatoA]);
    await estabilizar(f);
    return f;
  }

  async function adicionar(f: ComponentFixture<FatosTab>, valor: string): Promise<TestRequest> {
    const el = f.nativeElement as HTMLElement;
    const campo = el.querySelector<HTMLInputElement>('#novo-fato')!;
    campo.value = valor;
    campo.dispatchEvent(new Event('input'));
    await estabilizar(f);
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    await estabilizar(f);
    return http.expectOne((r) => r.method === 'POST');
  }

  it('adicionar com erro na conversa atual: só o detail', async () => {
    const f = await abrir();
    erroHttp(await adicionar(f, 'novo'), 409, 'Fato duplicado');
    await estabilizar(f);
    expect(mensagensAvisos()).toEqual(['erro|Fato duplicado']);
  });

  it('adicionar com erro depois de ir para B: prefixo com o jid de A e o detail', async () => {
    const f = await abrir();
    const post = await adicionar(f, 'novo');
    await trocar(f, B);
    http.expectOne(`/api/conversas/${B}/fatos`).flush([]);
    await estabilizar(f);
    erroHttp(post, 422, 'texto: vazio');
    await estabilizar(f);
    expect(mensagensAvisos()).toEqual([`erro|Grupo: texto: vazio`]);
  });

  it('adicionar com sucesso depois de ir para B: prefixo e o fato não entra na lista de B', async () => {
    const f = await abrir();
    const post = await adicionar(f, 'fato só de a');
    await trocar(f, B);
    http.expectOne(`/api/conversas/${B}/fatos`).flush([]);
    await estabilizar(f);
    post.flush({ ...fatoA, id: 11, texto: 'fato só de a' });
    await estabilizar(f);
    expect(mensagensAvisos()).toEqual([`sucesso|Grupo: Fato adicionado.`]);
    expect(texto(f.nativeElement)).not.toContain('fato só de a');
    expect(texto(f.nativeElement)).toContain('Nenhum fato guardado');
  });

  it('adicionar com sucesso depois de sair e voltar para A: sem prefixo e sem duplicar', async () => {
    const f = await abrir();
    const post = await adicionar(f, 'fato novo');
    await trocar(f, B);
    await trocar(f, A);
    const novo = { ...fatoA, id: 11, texto: 'fato novo' };
    // A nova carga já traz o fato que estava sendo salvo.
    http.expectOne(`/api/conversas/${A}/fatos`).flush([fatoA, novo]);
    await estabilizar(f);
    post.flush(novo);
    await estabilizar(f);
    expect(mensagensAvisos()).toEqual(['sucesso|Fato adicionado.']);
    const linhas = (f.nativeElement as HTMLElement).querySelectorAll('tbody tr');
    expect(linhas.length).toBe(2);
  });

  it('apagar com erro depois de ir para B: prefixo; na atual: sem prefixo', async () => {
    const f = await abrir();
    const apagar = () =>
      Array.from((f.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>('button')).find((b) =>
        (b.getAttribute('aria-label') ?? '').startsWith('Apagar fato'),
      );
    await clicar(f, apagar());
    erroHttp(http.expectOne((r) => r.method === 'DELETE'), 500, 'erro x');
    await estabilizar(f);
    await clicar(f, apagar());
    const del = http.expectOne((r) => r.method === 'DELETE');
    await trocar(f, B);
    http.expectOne(`/api/conversas/${B}/fatos`).flush([]);
    await estabilizar(f);
    erroHttp(del, 404, 'Fato não encontrado');
    await estabilizar(f);
    expect(mensagensAvisos()).toEqual(['erro|erro x', `erro|Grupo: Fato não encontrado`]);
  });

  it('conversa fora da lista e nunca aberta: prefixo "Conversa N", nunca "undefined"', async () => {
    TestBed.inject(ConversasService).lista.set([]);
    const f = await abrir();
    const post = await adicionar(f, 'x');
    await trocar(f, B);
    http.expectOne(`/api/conversas/${B}/fatos`).flush([]);
    await estabilizar(f);
    erroHttp(post, 500, undefined);
    await estabilizar(f);
    expect(mensagensAvisos()).toEqual([
      `erro|Conversa ${A}: Não foi possível adicionar o fato. (HTTP 500)`,
    ]);
  });
});

// -------------------------------------------------------------------------------------------
describe('QA volta 2: detalhe da conversa, avisos e troca de conversa', () => {
  function servirApoio(): void {
    for (const r of http.match((x) => ['/api/opcoes', '/api/agentes', '/api/servicos'].includes(x.url))) {
      if (r.request.url === '/api/opcoes') {
        r.flush({ modelos: [], ferramentas: [], tipos_destino: ['AGENTE', 'SERVICO'] });
      } else r.flush([]);
    }
  }

  async function abrir(id: number, c: Conversa): Promise<ComponentFixture<ConversaPage>> {
    const f = await criar(ConversaPage, id);
    servirApoio();
    await estabilizar(f);
    servirApoio();
    http.expectOne((r) => r.method === 'GET' && r.url === `/api/conversas/${id}`).flush(c);
    await estabilizar(f);
    return f;
  }

  async function salvarApelido(f: ComponentFixture<ConversaPage>, valor: string): Promise<TestRequest> {
    const el = f.nativeElement as HTMLElement;
    const campo = el.querySelector<HTMLInputElement>('#conversa-apelido')!;
    campo.value = valor;
    campo.dispatchEvent(new Event('input'));
    await estabilizar(f);
    await clicar(f, botao(el, 'Salvar apelido'));
    return http.expectOne((r) => r.method === 'PUT');
  }

  async function irPara(f: ComponentFixture<ConversaPage>, id: number, c: Conversa): Promise<void> {
    await trocar(f, id);
    http.expectOne((r) => r.method === 'GET' && r.url === `/api/conversas/${id}`).flush(c);
    await estabilizar(f);
  }

  it('erro na conversa atual: só o detail, sem prefixo', async () => {
    const f = await abrir(A, conversa(A, JID_A, { apelido: 'Família' }));
    erroHttp(await salvarApelido(f, 'Novo'), 422, 'apelido: longo demais');
    await estabilizar(f);
    expect(mensagensAvisos()).toEqual(['erro|apelido: longo demais']);
  });

  it('erro depois de ir para B: prefixo com o apelido de A mesmo havendo detail', async () => {
    const f = await abrir(A, conversa(A, JID_A, { apelido: 'Família' }));
    const put = await salvarApelido(f, 'Novo');
    await irPara(f, B, conversa(B, JID_B, { apelido: 'Abner' }));
    erroHttp(put, 409, 'Conflito');
    await estabilizar(f);
    expect(mensagensAvisos()).toEqual(['erro|Família: Conflito']);
    expect(texto(f.nativeElement)).toContain('Abner');
  });

  it('sucesso depois de ir para B: prefixo com o jid de A (sem apelido) e B intacto', async () => {
    const f = await abrir(A, conversa(A, JID_A));
    const put = await salvarApelido(f, 'Novo');
    await irPara(f, B, conversa(B, JID_B, { apelido: 'Abner' }));
    put.flush(conversa(A, JID_A, { apelido: 'Novo' }));
    await estabilizar(f);
    expect(mensagensAvisos()).toEqual([`sucesso|Grupo: Apelido salvo.`]);
    const campo = (f.nativeElement as HTMLElement).querySelector<HTMLInputElement>('#conversa-apelido')!;
    expect(campo.value).toBe('Abner');
  });

  it('autorizar recusado (409) depois de ir para B: prefixo e detail', async () => {
    const f = await abrir(A, conversa(A, JID_A, { autorizada: false, apelido: 'Família' }));
    // Spec 24b: o interruptor virou segmentado Sim/Não
    const sw = (f.nativeElement as HTMLElement).querySelector<HTMLElement>('#conversa-autorizada-sim');
    expect(sw).not.toBeNull();
    sw!.click();
    await estabilizar(f);
    const put = http.expectOne((r) => r.method === 'PUT');
    await irPara(f, B, conversa(B, JID_B, { apelido: 'Abner' }));
    erroHttp(put, 409, 'Defina um destino antes de autorizar');
    await estabilizar(f);
    // Spec 24b: o 409 de autorizar sem destino tem o texto da tela, não o detail técnico
    expect(mensagensAvisos()).toEqual(['erro|Família: Defina o destino da conversa antes de autorizar.']);
  });

  it('erro depois de sair e voltar para A: sem prefixo (é a conversa atual)', async () => {
    const f = await abrir(A, conversa(A, JID_A, { apelido: 'Família' }));
    const put = await salvarApelido(f, 'Novo');
    await trocar(f, B);
    await irPara(f, A, conversa(A, JID_A, { apelido: 'Família' }));
    erroHttp(put, 500, 'falhou');
    await estabilizar(f);
    expect(mensagensAvisos()).toEqual(['erro|falhou']);
  });

  it('sucesso depois de sair e voltar para A: sem prefixo (é a conversa atual)', async () => {
    const f = await abrir(A, conversa(A, JID_A, { apelido: 'Família' }));
    const put = await salvarApelido(f, 'Novo');
    await trocar(f, B);
    await irPara(f, A, conversa(A, JID_A, { apelido: 'Família' }));
    put.flush(conversa(A, JID_A, { apelido: 'Novo' }));
    await estabilizar(f);
    expect(mensagensAvisos()).toEqual(['sucesso|Apelido salvo.']);
  });

  it('carga de A cancelada ao ir para B antes de responder', async () => {
    const f = await criar(ConversaPage, A);
    servirApoio();
    const ra = http.expectOne((r) => r.method === 'GET' && r.url === `/api/conversas/${A}`);
    await irPara(f, B, conversa(B, JID_B, { apelido: 'Abner' }));
    expect(ra.cancelled).toBe(true);
    expect(texto(f.nativeElement)).toContain('Abner');
    expect(texto(f.nativeElement)).not.toContain(JID_A);
  });
});
