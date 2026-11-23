// QA volta 3 da spec 01: regra dos avisos do painel.
// - Prefixo se e somente se a conversa da resposta (por id) não for a da tela agora, ou o
//   componente foi destruído.
// - Rótulo inclui o número ("<nome> (<numero_apelido>)" ou "#<numero_id>") quando outra conversa
//   conhecida tem o mesmo jid (ConversasService.nomear/rotulo).
// Ataques: mesmo jid em dois números (com e sem apelido do número), conversa que deixa de ser
// ambígua depois de excluída, componente destruído (perfil, resumo, fatos, detalhe), A -> B -> A
// em todas as telas, sucesso e erro. API sempre simulada (HttpTestingController).
import { provideMarkdown } from 'ngx-markdown';
import { Component, Type, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import {
  HttpTestingController,
  TestRequest,
  provideHttpClientTesting,
} from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { provideSpartanHlm } from '@spartan-ng/helm/utils';
import { of } from 'rxjs';
import { Conversa, Status } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { StatusService } from '../core/status.service';
import { Avisos } from '../shared/avisos';
import { Confirmacao } from '../shared/confirmacao';
import { ConversasService } from './conversas.service';
import { ConversaPage } from './conversa.page';
import { FatosTab } from './memoria/fatos.tab';
import { PerfilTab } from './memoria/perfil.tab';
import { ResumoTab } from './memoria/resumo.tab';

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

// Mesmo jid (grupo com hífen) cadastrado em dois números; C é outra conversa qualquer.
const JID = '5511999990000-1600000000@g.us';
const JID_C = '5511988887777@s.whatsapp.net';
const A = 7; // número 1, apelido do número "Principal"
const B = 9; // número 2, sem apelido do número
const C = 5; // número 1, outro jid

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

const convA = (extra: Partial<Conversa> = {}) => conversa(A, JID, extra);
const convB = (extra: Partial<Conversa> = {}) =>
  conversa(B, JID, { numero_id: 2, numero_apelido: null, ...extra });
const convC = (extra: Partial<Conversa> = {}) => conversa(C, JID_C, extra);

// Spec 40, D2: sem apelido, o chat aparece como a pessoa o conhece (grupo: "Grupo"; pessoa: telefone).
const NOME_G = 'Grupo';
const NOME_C = '11 98888-7777';
const ROT_A = `${NOME_G} (Principal)`;
const ROT_B = `${NOME_G} (#2)`;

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
let servico: ConversasService;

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
  servico = TestBed.inject(ConversasService);
  servico.lista.set([convA(), convB(), convC()]);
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

async function digitar<T>(f: ComponentFixture<T>, seletor: string, valor: string): Promise<void> {
  const el = (f.nativeElement as HTMLElement).querySelector<HTMLInputElement | HTMLTextAreaElement>(
    seletor,
  );
  if (!el) throw new Error(`campo ${seletor} não encontrado`);
  el.value = valor;
  el.dispatchEvent(new Event('input'));
  await estabilizar(f);
}

// Remove a conversa pelo serviço (como se tivesse sido apagada na própria aba do painel).
function excluirPeloServico(id: number): void {
  servico.excluir(id).subscribe();
  http
    .expectOne((r) => r.method === 'DELETE' && r.url === `/api/conversas/${id}`)
    .flush(null, { status: 204, statusText: 'No Content' });
}

// -------------------------------------------------------------------------------------------
describe('QA volta 3: ConversasService.nomear / rotulo', () => {
  it('jid único entre as conhecidas: só o jid, sem número', () => {
    expect(servico.rotulo(C)).toBe(NOME_C);
    expect(servico.nomear(convC(), NOME_C)).toBe(NOME_C);
  });

  it('mesmo jid em dois números: com apelido do número e com "#<numero_id>"', () => {
    expect(servico.rotulo(A)).toBe(ROT_A);
    expect(servico.rotulo(B)).toBe(ROT_B);
  });

  it('nome personalizado (apelido da conversa) também ganha o número quando o jid é ambíguo', () => {
    expect(servico.nomear(convA({ apelido: 'Família' }), 'Família')).toBe('Família (Principal)');
    expect(servico.nomear(convB({ apelido: 'Família' }), 'Família')).toBe('Família (#2)');
  });

  it('numero_apelido vazio ("") cai no "#<numero_id>", nunca "X ()"', () => {
    servico.lista.set([convA({ numero_apelido: '' }), convB()]);
    expect(servico.rotulo(A)).toBe(`${NOME_G} (#1)`);
  });

  it('três números com o mesmo jid: cada um com o próprio número', () => {
    const d = conversa(11, JID, { numero_id: 3, numero_apelido: 'Loja' });
    servico.lista.set([convA(), convB(), d]);
    expect([servico.rotulo(A), servico.rotulo(B), servico.rotulo(11)]).toEqual([
      ROT_A,
      ROT_B,
      `${NOME_G} (Loja)`,
    ]);
  });

  it('a própria conversa repetida (lista + vistas) não se torna ambígua consigo mesma', () => {
    servico.lista.set([convA(), convC()]);
    servico.obter(A).subscribe();
    http.expectOne(`/api/conversas/${A}`).flush(convA());
    expect(servico.rotulo(A)).toBe(NOME_G);
  });

  it('gêmeo conhecido só por ter sido aberto (vistas), fora da lista: ambíguo', () => {
    servico.lista.set([convA()]);
    servico.obter(B).subscribe();
    http.expectOne(`/api/conversas/${B}`).flush(convB());
    expect(servico.rotulo(A)).toBe(ROT_A);
  });

  it('gêmeo só na lista, excluído: a outra deixa de ser ambígua', () => {
    excluirPeloServico(B);
    expect(servico.rotulo(A)).toBe(NOME_G);
  });

  it('gêmeo aberto (vistas) e excluído: a outra deixa de ser ambígua', () => {
    servico.obter(B).subscribe();
    http.expectOne(`/api/conversas/${B}`).flush(convB());
    excluirPeloServico(B);
    expect(servico.lista().some((c) => c.id === B)).toBe(false);
    expect(servico.rotulo(A)).toBe(NOME_G);
  });

  it('gêmeo alterado pelo painel (entra em vistas) e depois excluído: deixa de ser ambíguo', () => {
    servico.alterar(B, { apelido: 'x' }).subscribe();
    http.expectOne((r) => r.method === 'PUT' && r.url === `/api/conversas/${B}`).flush(convB({ apelido: 'x' }));
    excluirPeloServico(B);
    expect(servico.rotulo(A)).toBe(NOME_G);
  });

  it('exclusão que falha (500) não tira a ambiguidade', () => {
    servico.excluir(B).subscribe({ error: () => undefined });
    erroHttp(http.expectOne((r) => r.method === 'DELETE'), 500, 'falhou');
    expect(servico.rotulo(A)).toBe(ROT_A);
  });

  it('conversa desconhecida: "Conversa N", sem número nem "undefined"', () => {
    expect(servico.rotulo(999)).toBe('Conversa 999');
  });
});

// -------------------------------------------------------------------------------------------
// Cada tela sabe abrir uma conversa (servindo as cargas), disparar uma ação e dizer qual
// mensagem a ação dá. Os mesmos cenários rodam em todas.
interface Tela<T> {
  nome: string;
  tipo: Type<T>;
  servirCarga(f: ComponentFixture<T>, id: number, c: Conversa): Promise<void>;
  acionar(f: ComponentFixture<T>, id: number): Promise<TestRequest>;
  responderOk(r: TestRequest, id: number): void;
  ok: string;
  // Prefixo esperado para a conversa c quando ela não está na tela.
  rotulo(c: Conversa, ambigua: boolean): string;
}

function servirApoio(): void {
  for (const r of http.match((x) => ['/api/opcoes', '/api/agentes', '/api/servicos'].includes(x.url))) {
    if (r.request.url === '/api/opcoes') {
      r.flush({ modelos: [], ferramentas: [], tipos_destino: ['AGENTE', 'SERVICO'] });
    } else r.flush([]);
  }
}

const nomeSemApelido = (c: Conversa) => c.apelido || (c.jid.endsWith('@g.us') ? NOME_G : NOME_C);
const rotuloPorJid = (c: Conversa, ambigua: boolean) =>
  ambigua ? `${nomeSemApelido(c)} (${c.numero_apelido || `#${c.numero_id}`})` : nomeSemApelido(c);

const perfilTela: Tela<PerfilTab> = {
  nome: 'perfil',
  tipo: PerfilTab,
  async servirCarga(f, id) {
    http
      .expectOne(`/api/conversas/${id}/perfil`)
      .flush({ conversa_id: id, conteudo_md: `# perfil ${id}`, atualizado_em: null });
    await estabilizar(f);
  },
  async acionar(f) {
    await clicar(f, botao(f.nativeElement, 'Editar'));
    await digitar(f, '#perfil-md', 'texto novo');
    await clicar(f, botao(f.nativeElement, 'Salvar'));
    return http.expectOne((r) => r.method === 'PUT');
  },
  responderOk(r, id) {
    r.flush({ conversa_id: id, conteudo_md: 'texto novo', atualizado_em: null });
  },
  ok: 'Perfil salvo.',
  rotulo: rotuloPorJid,
};

const resumoTela: Tela<ResumoTab> = {
  nome: 'resumo (salvar)',
  tipo: ResumoTab,
  async servirCarga(f, id) {
    http
      .expectOne(`/api/conversas/${id}/resumo`)
      .flush({ conversa_id: id, resumo: `resumo ${id}`, atualizado_em: null });
    await estabilizar(f);
  },
  async acionar(f) {
    await clicar(f, botao(f.nativeElement, 'Editar'));
    await digitar(f, '#resumo-texto', 'resumo novo');
    await clicar(f, botao(f.nativeElement, 'Salvar'));
    return http.expectOne((r) => r.method === 'PUT');
  },
  responderOk(r, id) {
    r.flush({ conversa_id: id, resumo: 'resumo novo', atualizado_em: null });
  },
  ok: 'Resumo salvo.',
  rotulo: rotuloPorJid,
};

const resumoApagarTela: Tela<ResumoTab> = {
  ...resumoTela,
  nome: 'resumo (apagar)',
  async acionar(f) {
    await clicar(f, botao(f.nativeElement, 'Apagar'));
    return http.expectOne((r) => r.method === 'DELETE');
  },
  responderOk(r) {
    r.flush(null, { status: 204, statusText: 'No Content' });
  },
  ok: 'Resumo apagado.',
};

const fatosTela: Tela<FatosTab> = {
  nome: 'fatos (adicionar)',
  tipo: FatosTab,
  async servirCarga(f, id) {
    http.expectOne(`/api/conversas/${id}/fatos`).flush([
      { id: 100 + id, conversa_id: id, texto: `fato ${id}`, origem: 'manual', criado_em: '2026-09-10T10:00:00' },
    ]);
    await estabilizar(f);
  },
  async acionar(f) {
    await digitar(f, '#novo-fato', 'fato novo');
    (f.nativeElement as HTMLElement).querySelector('form')!.dispatchEvent(new Event('submit'));
    await estabilizar(f);
    return http.expectOne((r) => r.method === 'POST');
  },
  responderOk(r, id) {
    r.flush({ id: 500, conversa_id: id, texto: 'fato novo', origem: 'manual', criado_em: '2026-09-10T10:00:00' });
  },
  ok: 'Fato adicionado.',
  rotulo: rotuloPorJid,
};

const fatosApagarTela: Tela<FatosTab> = {
  ...fatosTela,
  nome: 'fatos (apagar)',
  async acionar(f) {
    const b = Array.from(
      (f.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>('button'),
    ).find((x) => (x.getAttribute('aria-label') ?? '').startsWith('Apagar fato'));
    await clicar(f, b);
    return http.expectOne((r) => r.method === 'DELETE');
  },
  responderOk(r) {
    r.flush(null, { status: 204, statusText: 'No Content' });
  },
  ok: 'Fato apagado.',
};

const detalheTela: Tela<ConversaPage> = {
  nome: 'detalhe (apelido)',
  tipo: ConversaPage,
  async servirCarga(f, id, c) {
    servirApoio();
    await estabilizar(f);
    servirApoio();
    http.expectOne((r) => r.method === 'GET' && r.url === `/api/conversas/${id}`).flush(c);
    await estabilizar(f);
  },
  async acionar(f) {
    await digitar(f, '#conversa-apelido', 'Novo apelido');
    await clicar(f, botao(f.nativeElement, 'Salvar apelido'));
    return http.expectOne((r) => r.method === 'PUT');
  },
  responderOk(r, id) {
    r.flush(id === A ? convA({ apelido: 'Novo apelido' }) : convB({ apelido: 'Novo apelido' }));
  },
  ok: 'Apelido salvo.',
  // O detalhe cita o apelido da conversa quando há.
  rotulo: (c, ambigua) => {
    const nome = nomeSemApelido(c);
    return ambigua ? `${nome} (${c.numero_apelido || `#${c.numero_id}`})` : nome;
  },
};

const telas = [perfilTela, resumoTela, resumoApagarTela, fatosTela, fatosApagarTela, detalheTela] as Tela<unknown>[];

const conv = (id: number) => (id === A ? convA() : id === B ? convB() : convC());

for (const tela of telas) {
  describe(`QA volta 3: avisos em ${tela.nome}`, () => {
    async function abrir(id: number): Promise<ComponentFixture<unknown>> {
      const f = TestBed.createComponent(tela.tipo);
      f.componentRef.setInput('id', id);
      await estabilizar(f);
      await tela.servirCarga(f, id, conv(id));
      return f;
    }
    async function ir(f: ComponentFixture<unknown>, id: number): Promise<void> {
      f.componentRef.setInput('id', id);
      await estabilizar(f);
      await tela.servirCarga(f, id, conv(id));
    }
    async function responder(f: ComponentFixture<unknown> | null, r: TestRequest, id: number, sucesso: boolean) {
      if (sucesso) tela.responderOk(r, id);
      else erroHttp(r, 500, 'falhou');
      if (f) await estabilizar(f);
    }
    const esperado = (sucesso: boolean, prefixo?: string) => {
      const msg = sucesso ? tela.ok : 'falhou';
      return `${sucesso ? 'sucesso' : 'erro'}|${prefixo ? `${prefixo}: ` : ''}${msg}`;
    };

    for (const sucesso of [true, false]) {
      const qual = sucesso ? 'sucesso' : 'erro';

      it(`${qual} na conversa atual (jid ambíguo): sem prefixo`, async () => {
        const f = await abrir(A);
        await responder(f, await tela.acionar(f, A), A, sucesso);
        expect(mensagensAvisos()).toEqual([esperado(sucesso)]);
      });

      it(`${qual} de A (com apelido do número) chegando em B, mesmo jid: prefixo com "(Principal)"`, async () => {
        const f = await abrir(A);
        const r = await tela.acionar(f, A);
        await ir(f, B);
        await responder(f, r, A, sucesso);
        expect(mensagensAvisos()).toEqual([esperado(sucesso, tela.rotulo(convA(), true))]);
      });

      it(`${qual} de B (sem apelido do número) chegando em A, mesmo jid: prefixo com "(#2)"`, async () => {
        const f = await abrir(B);
        const r = await tela.acionar(f, B);
        await ir(f, A);
        await responder(f, r, B, sucesso);
        expect(mensagensAvisos()).toEqual([esperado(sucesso, tela.rotulo(convB(), true))]);
      });

      it(`${qual} de A chegando em C (jid diferente): prefixo ainda com o número de A`, async () => {
        const f = await abrir(A);
        const r = await tela.acionar(f, A);
        await ir(f, C);
        await responder(f, r, A, sucesso);
        expect(mensagensAvisos()).toEqual([esperado(sucesso, tela.rotulo(convA(), true))]);
      });

      it(`${qual} de C (jid único) chegando em A: prefixo sem número`, async () => {
        const f = await abrir(C);
        const r = await tela.acionar(f, C);
        await ir(f, A);
        await responder(f, r, C, sucesso);
        expect(mensagensAvisos()).toEqual([esperado(sucesso, tela.rotulo(convC(), false))]);
      });

      it(`${qual} A -> B -> A: sem prefixo (é a conversa da tela)`, async () => {
        const f = await abrir(A);
        const r = await tela.acionar(f, A);
        await ir(f, B);
        await ir(f, A);
        await responder(f, r, A, sucesso);
        expect(mensagensAvisos()).toEqual([esperado(sucesso)]);
      });

      it(`${qual} A -> B -> A -> B: prefixo de novo`, async () => {
        const f = await abrir(A);
        const r = await tela.acionar(f, A);
        await ir(f, B);
        await ir(f, A);
        await ir(f, B);
        await responder(f, r, A, sucesso);
        expect(mensagensAvisos()).toEqual([esperado(sucesso, tela.rotulo(convA(), true))]);
      });

      it(`${qual} depois de o componente ser destruído (mesmo id): prefixo`, async () => {
        const f = await abrir(A);
        const r = await tela.acionar(f, A);
        f.destroy();
        await responder(null, r, A, sucesso);
        expect(mensagensAvisos()).toEqual([esperado(sucesso, tela.rotulo(convA(), true))]);
      });

      it(`${qual} depois de destruído, conversa de jid único: prefixo sem número`, async () => {
        const f = await abrir(C);
        const r = await tela.acionar(f, C);
        f.destroy();
        await responder(null, r, C, sucesso);
        expect(mensagensAvisos()).toEqual([esperado(sucesso, tela.rotulo(convC(), false))]);
      });

      it(`${qual} de A em C depois de o gêmeo B ser excluído: prefixo sem número`, async () => {
        // B foi aberto antes (fica conhecido também fora da lista) e depois apagado.
        servico.obter(B).subscribe();
        http.expectOne((x) => x.method === 'GET' && x.url === `/api/conversas/${B}`).flush(convB());
        const f = await abrir(A);
        const r = await tela.acionar(f, A);
        excluirPeloServico(B);
        await ir(f, C);
        await responder(f, r, A, sucesso);
        expect(mensagensAvisos()).toEqual([esperado(sucesso, tela.rotulo(convA(), false))]);
      });

      it(`${qual} de A em C com o gêmeo B excluído só da lista (nunca aberto): prefixo sem número`, async () => {
        const f = await abrir(A);
        const r = await tela.acionar(f, A);
        excluirPeloServico(B);
        await ir(f, C);
        await responder(f, r, A, sucesso);
        expect(mensagensAvisos()).toEqual([esperado(sucesso, tela.rotulo(convA(), false))]);
      });
    }
  });
}

// -------------------------------------------------------------------------------------------
describe('QA volta 3: detalhe, apagar a conversa', () => {
  async function abrir(id: number, c: Conversa): Promise<ComponentFixture<ConversaPage>> {
    const f = TestBed.createComponent(ConversaPage);
    f.componentRef.setInput('id', id);
    await estabilizar(f);
    await detalheTela.servirCarga(f, id, c);
    return f;
  }
  async function ir(f: ComponentFixture<ConversaPage>, id: number, c: Conversa): Promise<void> {
    f.componentRef.setInput('id', id);
    await estabilizar(f);
    http.expectOne((r) => r.method === 'GET' && r.url === `/api/conversas/${id}`).flush(c);
    await estabilizar(f);
  }
  function apagar(f: ComponentFixture<ConversaPage>): TestRequest {
    (f.componentInstance as unknown as { excluir(): void }).excluir();
    return http.expectOne((r) => r.method === 'DELETE');
  }

  it('apagar A na tela de A: sem prefixo', async () => {
    const f = await abrir(A, convA());
    apagar(f).flush(null, { status: 204, statusText: 'No Content' });
    await estabilizar(f);
    expect(mensagensAvisos()).toEqual(['sucesso|Conversa apagada.']);
  });

  it('apagar A, resposta chega em B (mesmo jid): prefixo com o número de A, B não sai da tela', async () => {
    const f = await abrir(A, convA({ apelido: 'Família' }));
    const del = apagar(f);
    await ir(f, B, convB());
    del.flush(null, { status: 204, statusText: 'No Content' });
    await estabilizar(f);
    expect(mensagensAvisos()).toEqual(['sucesso|Família (Principal): Conversa apagada.']);
    expect(texto(f.nativeElement)).toContain(JID);
  });

  it('apagar A com erro, resposta em B: prefixo com o número de A', async () => {
    const f = await abrir(A, convA());
    const del = apagar(f);
    await ir(f, B, convB());
    erroHttp(del, 409, 'em uso');
    await estabilizar(f);
    expect(mensagensAvisos()).toEqual([`erro|${ROT_A}: em uso`]);
  });

  it('apagar A e destruir o componente antes da resposta: prefixo', async () => {
    const f = await abrir(A, convA());
    const del = apagar(f);
    f.destroy();
    del.flush(null, { status: 204, statusText: 'No Content' });
    expect(mensagensAvisos()).toEqual([`sucesso|${ROT_A}: Conversa apagada.`]);
  });

  it('apagar A, A -> B -> A antes da resposta: sem prefixo', async () => {
    const f = await abrir(A, convA());
    const del = apagar(f);
    await ir(f, B, convB());
    await ir(f, A, convA());
    del.flush(null, { status: 204, statusText: 'No Content' });
    await estabilizar(f);
    expect(mensagensAvisos()).toEqual(['sucesso|Conversa apagada.']);
  });

  it('depois de apagar A (gêmeo de B), aviso de B fora da tela sai sem número', async () => {
    const f = await abrir(A, convA());
    apagar(f).flush(null, { status: 204, statusText: 'No Content' });
    await estabilizar(f);
    avisos.fechar(avisos.lista()[0].id);
    await ir(f, B, convB());
    const put = await detalheTela.acionar(f, B);
    await ir(f, C, convC());
    erroHttp(put, 500, 'falhou');
    await estabilizar(f);
    expect(mensagensAvisos()).toEqual([`erro|${NOME_G}: falhou`]);
  });
});
