// QA da spec 08 (painel): botão "Apagar dados do cliente" (exclusão por titular) no detalhe da
// conversa do atendimento. API sempre simulada (HttpTestingController); nada de backend de verdade.
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { Subject } from 'rxjs';
import { provideSpartanHlm } from '@spartan-ng/helm/utils';
import { DetalheAtendimento, ExclusaoContato } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { Avisos } from '../shared/avisos';
import { Confirmacao, PerguntaConfirmacao } from '../shared/confirmacao';
import { AtendimentoConversaPage } from './atendimento-conversa.page';

@Component({ template: '' })
class Vazio {}

const BASE = '/api/atendimento';
const JID = '5542999990010@s.whatsapp.net';
const URL_DELETE = `${BASE}/contatos/2/${encodeURIComponent(JID)}`;
const ROTULO = 'Apagar dados do cliente';

function detalhe(extra: Partial<DetalheAtendimento> = {}): DetalheAtendimento {
  return {
    conversa_id: 10,
    numero_id: 2,
    numero_apelido: 'João - Vendas',
    jid: JID,
    nome: 'Maria',
    estado: 'humano',
    ultimo_cliente_em: '2026-10-16T09:00:00',
    ultimo_humano_em: '2026-10-16T09:01:00',
    ultima_mensagem_em: '2026-10-16T09:03:00',
    bloqueado: false,
    ultima_mensagem: 'oi',
    mensagens: [],
    eventos: [],
    pedidos: [],
    aguardando_humano_desde: null,
    motivo_transferencia: null,
    ...extra,
  };
}

const APAGADO: ExclusaoContato = { conversas: 1, mensagens: 7, pedidos: 2, eventos: 3, uso_anonimizado: 0 };

class ConfirmacaoFalsa {
  readonly perguntas: PerguntaConfirmacao[] = [];
  readonly respostas: Subject<boolean>[] = [];
  perguntar = vi.fn((p: PerguntaConfirmacao) => {
    this.perguntas.push(p);
    const s = new Subject<boolean>();
    this.respostas.push(s);
    return s.asObservable();
  });
  responder(sim: boolean): void {
    const s = this.respostas.at(-1)!;
    s.next(sim);
    s.complete();
  }
}

let http: HttpTestingController;
let confirmacao: ConfirmacaoFalsa;

function el(f: ComponentFixture<unknown>): HTMLElement {
  return f.nativeElement as HTMLElement;
}

function texto(e: Element | null | undefined): string {
  return (e?.textContent ?? '').replace(/\s+/g, ' ').trim();
}

async function bombear(f: ComponentFixture<unknown>, vezes = 3): Promise<void> {
  for (let i = 0; i < vezes; i++) {
    f.detectChanges();
    await new Promise((r) => setTimeout(r, 0));
  }
  f.detectChanges();
}

function avisos(): string[] {
  return TestBed.inject(Avisos)
    .lista()
    .map((a) => `${a.tipo}|${a.mensagem}`);
}

function botao(f: ComponentFixture<unknown>, rotulo: string): HTMLButtonElement {
  const b = Array.from(el(f).querySelectorAll<HTMLButtonElement>('button')).find((x) => texto(x) === rotulo);
  if (!b) throw new Error(`botão "${rotulo}" não encontrado`);
  return b;
}

function deletes() {
  return http.match((r) => r.method === 'DELETE');
}

async function abrir(d: DetalheAtendimento = detalhe()): Promise<ComponentFixture<AtendimentoConversaPage>> {
  const f = TestBed.createComponent(AtendimentoConversaPage);
  f.componentRef.setInput('id', d.conversa_id);
  await bombear(f);
  http.expectOne((r) => r.method === 'GET' && r.url === `${BASE}/conversas/${d.conversa_id}`).flush(d);
  await bombear(f);
  return f;
}

beforeEach(() => {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  confirmacao = new ConfirmacaoFalsa();
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: '**', component: Vazio }]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      provideSpartanHlm(),
      { provide: Confirmacao, useValue: confirmacao },
    ],
  });
  http = TestBed.inject(HttpTestingController);
});

afterEach(() => {
  vi.restoreAllMocks();
  localStorage.clear();
});

describe('QA spec 08: Apagar dados do cliente', () => {
  it('pede confirmação antes de chamar a API, dizendo quem e em qual número', async () => {
    const f = await abrir();
    botao(f, ROTULO).click();
    await bombear(f);
    expect(confirmacao.perguntar).toHaveBeenCalledTimes(1);
    const p = confirmacao.perguntas[0];
    expect(p.titulo).toBe(ROTULO);
    expect(p.mensagem).toContain('Maria');
    expect(p.mensagem).toContain('João - Vendas');
    expect(deletes()).toHaveLength(0);
    f.destroy();
  });

  it('cancelar não chama a API nem sai da tela', async () => {
    const nav = vi.spyOn(TestBed.inject(Router), 'navigate');
    const f = await abrir();
    botao(f, ROTULO).click();
    await bombear(f);
    confirmacao.responder(false);
    await bombear(f);
    expect(deletes()).toHaveLength(0);
    expect(nav).not.toHaveBeenCalled();
    expect(botao(f, ROTULO).disabled).toBe(false);
    f.destroy();
  });

  it('fechar a confirmação sem resposta (completa vazio) não chama a API', async () => {
    const f = await abrir();
    botao(f, ROTULO).click();
    await bombear(f);
    confirmacao.respostas[0].complete();
    await bombear(f);
    expect(deletes()).toHaveLength(0);
    expect(botao(f, ROTULO).disabled).toBe(false);
    f.destroy();
  });

  it('confirmado: DELETE com o jid codificado, aviso com as contagens, recarrega a lista e volta para /atendimento', async () => {
    const nav = vi.spyOn(TestBed.inject(Router), 'navigate');
    const f = await abrir();
    botao(f, ROTULO).click();
    await bombear(f);
    confirmacao.responder(true);
    await bombear(f);
    const [req] = deletes();
    expect(req.request.url).toBe(URL_DELETE);
    expect(req.request.url).toContain('%40');
    expect(req.request.headers.get('Authorization')).toBe('Bearer tok');
    expect(botao(f, ROTULO).disabled).toBe(true);
    req.flush(APAGADO);
    await bombear(f);
    expect(avisos().some((a) => a.startsWith('sucesso|') && a.includes('7 mensagens'))).toBe(true);
    expect(avisos().some((a) => a.includes('2 resposta'))).toBe(true);
    expect(nav).toHaveBeenCalledWith(['/atendimento']);
    expect(http.match((r) => r.method === 'GET' && r.url === `${BASE}/conversas`).length).toBeGreaterThan(0);
    // A conversa apagada não é pedida de novo logo depois
    expect(http.match((r) => r.method === 'GET' && r.url === `${BASE}/conversas/10`)).toHaveLength(0);
    f.destroy();
  });

  it('zeros (já apagado por outra aba): aviso de sucesso e volta para a lista, sem erro', async () => {
    const nav = vi.spyOn(TestBed.inject(Router), 'navigate');
    const f = await abrir();
    botao(f, ROTULO).click();
    await bombear(f);
    confirmacao.responder(true);
    await bombear(f);
    deletes()[0].flush({ conversas: 0, mensagens: 0, pedidos: 0, eventos: 0, uso_anonimizado: 0 });
    await bombear(f);
    expect(avisos().some((a) => a.startsWith('erro|'))).toBe(false);
    expect(nav).toHaveBeenCalledWith(['/atendimento']);
    f.destroy();
  });

  it('cliques repetidos depois de confirmar: um DELETE só', async () => {
    const f = await abrir();
    const b = botao(f, ROTULO);
    b.click();
    await bombear(f);
    confirmacao.responder(true);
    b.click();
    b.click();
    await bombear(f);
    expect(confirmacao.perguntar).toHaveBeenCalledTimes(1);
    const reqs = deletes();
    expect(reqs).toHaveLength(1);
    reqs[0].flush(APAGADO);
    await bombear(f);
    f.destroy();
  });

  it('duas confirmações abertas respondidas sim: um DELETE só', async () => {
    const f = await abrir();
    const b = botao(f, ROTULO);
    b.click();
    b.click();
    await bombear(f);
    for (const s of confirmacao.respostas) {
      s.next(true);
      s.complete();
    }
    await bombear(f);
    expect(deletes()).toHaveLength(1);
    f.destroy();
  });

  it('erro 500 / rede: falha na tela, não sai da tela e o botão volta', async () => {
    const nav = vi.spyOn(TestBed.inject(Router), 'navigate');
    const f = await abrir();
    botao(f, ROTULO).click();
    await bombear(f);
    confirmacao.responder(true);
    await bombear(f);
    deletes()[0].error(new ProgressEvent('error'));
    await bombear(f);
    expect(avisos().some((a) => a.startsWith('erro|'))).toBe(true);
    expect(nav).not.toHaveBeenCalled();
    expect(botao(f, ROTULO).disabled).toBe(false);
    f.destroy();
  });

  it('422 com detail do servidor: mostra o detail', async () => {
    const f = await abrir();
    botao(f, ROTULO).click();
    await bombear(f);
    confirmacao.responder(true);
    await bombear(f);
    deletes()[0].flush(
      { detail: 'A exclusão de dados é de um contato (<número>@s.whatsapp.net), não de um grupo' },
      { status: 422, statusText: 'Unprocessable Entity' },
    );
    await bombear(f);
    expect(avisos().join(' ')).toContain('A exclusão de dados é de um contato');
    expect(botao(f, ROTULO).disabled).toBe(false);
    f.destroy();
  });

  it('404 (número apagado): erro na tela, sem navegar', async () => {
    const nav = vi.spyOn(TestBed.inject(Router), 'navigate');
    const f = await abrir();
    botao(f, ROTULO).click();
    await bombear(f);
    confirmacao.responder(true);
    await bombear(f);
    deletes()[0].flush({ detail: 'Número não encontrado' }, { status: 404, statusText: 'Not Found' });
    await bombear(f);
    expect(avisos().some((a) => a.startsWith('erro|') && a.includes('Número não encontrado'))).toBe(true);
    expect(nav).not.toHaveBeenCalled();
    f.destroy();
  });

  it('401 no DELETE: limpa o token e vai para o login', async () => {
    const nav = vi.spyOn(TestBed.inject(Router), 'navigate');
    const f = await abrir();
    botao(f, ROTULO).click();
    await bombear(f);
    confirmacao.responder(true);
    await bombear(f);
    deletes()[0].flush({ detail: 'token expirado' }, { status: 401, statusText: 'Unauthorized' });
    await bombear(f);
    expect(localStorage.getItem('assistente.token')).toBeNull();
    expect(nav).toHaveBeenCalledWith(['/login'], expect.objectContaining({ queryParams: expect.objectContaining({ motivo: 'sessao' }) }));
    expect(nav).not.toHaveBeenCalledWith(['/atendimento']);
    f.destroy();
  });

  it('contato bloqueado: a confirmação avisa que o bloqueio fica', async () => {
    const f = await abrir(detalhe({ bloqueado: true, estado: 'silenciada' }));
    botao(f, ROTULO).click();
    await bombear(f);
    expect(confirmacao.perguntas[0].mensagem).toContain('bloqueio');
    f.destroy();
  });

  it('sem nome: a confirmação usa o telefone legível', async () => {
    const f = await abrir(detalhe({ nome: null as unknown as string }));
    botao(f, ROTULO).click();
    await bombear(f);
    expect(confirmacao.perguntas[0].mensagem).toContain('42 99999-0010');
    expect(confirmacao.perguntas[0].mensagem).not.toContain('null');
    f.destroy();
  });

  it('trocou de conversa antes de confirmar: confirmar depois não apaga nada', async () => {
    const f = await abrir();
    botao(f, ROTULO).click();
    await bombear(f);
    f.componentRef.setInput('id', 11);
    await bombear(f);
    http.match((r) => r.method === 'GET' && r.url === `${BASE}/conversas/11`).forEach((r) =>
      r.flush(detalhe({ conversa_id: 11, jid: '5542999990011@s.whatsapp.net', nome: 'Pedro' })),
    );
    await bombear(f);
    confirmacao.responder(true);
    await bombear(f);
    expect(deletes()).toHaveLength(0);
    f.destroy();
  });

  it('trocou de conversa com o DELETE em voo: não leva a outra conversa para a lista e o aviso diz de quem era', async () => {
    const nav = vi.spyOn(TestBed.inject(Router), 'navigate');
    const f = await abrir();
    botao(f, ROTULO).click();
    await bombear(f);
    confirmacao.responder(true);
    await bombear(f);
    const [req] = deletes();
    f.componentRef.setInput('id', 11);
    await bombear(f);
    http.match((r) => r.method === 'GET' && r.url === `${BASE}/conversas/11`).forEach((r) =>
      r.flush(detalhe({ conversa_id: 11, jid: '5542999990011@s.whatsapp.net', nome: 'Pedro' })),
    );
    await bombear(f);
    req.flush(APAGADO);
    await bombear(f);
    expect(nav).not.toHaveBeenCalledWith(['/atendimento']);
    expect(avisos().some((a) => a.startsWith('sucesso|Maria:'))).toBe(true);
    // A tela nova (Pedro) continua utilizável
    expect(botao(f, ROTULO).disabled).toBe(false);
    f.destroy();
  });

  it('destruída com o DELETE em voo: não navega nem quebra', async () => {
    const nav = vi.spyOn(TestBed.inject(Router), 'navigate');
    const f = await abrir();
    botao(f, ROTULO).click();
    await bombear(f);
    confirmacao.responder(true);
    await bombear(f);
    const [req] = deletes();
    f.destroy();
    req.flush(APAGADO);
    await new Promise((r) => setTimeout(r, 0));
    expect(nav).not.toHaveBeenCalledWith(['/atendimento']);
    expect(avisos().some((a) => a.startsWith('sucesso|Maria:'))).toBe(true);
  });
});
