// Spec 37 na conversa do Atendimento: CA37.9 (verbos "Assumir conversa" e "Devolver à IA", Silenciar em
// "Mais ações", aviso de envio no estado IA), CA37.4 (silenciar conversa aguardando colaborador pede
// confirmação) e CA37.2 ("Atualizado às" e a falha do polling). API simulada; a confirmação é um dublê;
// só Date e setInterval são falsos; dados sintéticos.
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { provideSpartanHlm } from '@spartan-ng/helm/utils';
import { Subject } from 'rxjs';
import { DetalheAtendimento, Eu } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { EuService } from '../core/eu.service';
import { Avisos } from '../shared/avisos';
import { Confirmacao, PerguntaConfirmacao } from '../shared/confirmacao';
import { AtendimentoConversaPage } from './atendimento-conversa.page';
import { INTERVALO_ATENDIMENTO_MS } from './atendimento.service';

@Component({ template: '' })
class Vazio {}

const BASE = '/api/atendimento';

function detalhe(extra: Partial<DetalheAtendimento> = {}): DetalheAtendimento {
  return {
    conversa_id: 10,
    numero_id: 2,
    numero_apelido: 'João - Vendas',
    jid: '5542999990010@s.whatsapp.net',
    nome: 'Maria',
    estado: 'ia',
    ultimo_cliente_em: '2026-10-16T09:00:00',
    ultimo_humano_em: null,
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
let confirmacao: ConfirmacaoFalsa;

const AGORA = new Date(2026, 9, 16, 14, 30, 0);

beforeEach(() => {
  vi.useFakeTimers({ toFake: ['Date', 'setInterval', 'clearInterval'] });
  vi.setSystemTime(AGORA);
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
  TestBed.inject(EuService).definirMaster();
});

afterEach(() => {
  vi.useRealTimers();
  vi.restoreAllMocks();
  localStorage.clear();
});

const el = (f: ComponentFixture<unknown>) => f.nativeElement as HTMLElement;
const texto = (e: Element | null | undefined) => (e?.textContent ?? '').replace(/\s+/g, ' ').trim();

async function bombear(f: ComponentFixture<unknown>, vezes = 3): Promise<void> {
  for (let i = 0; i < vezes; i++) {
    f.detectChanges();
    await new Promise((r) => setTimeout(r, 0));
  }
  f.detectChanges();
}

const pedidoDetalhe = (id = 10): TestRequest =>
  http.expectOne((r) => r.method === 'GET' && r.url === `${BASE}/conversas/${id}`);

async function abrir(d: DetalheAtendimento = detalhe()): Promise<ComponentFixture<AtendimentoConversaPage>> {
  const f = TestBed.createComponent(AtendimentoConversaPage);
  f.componentRef.setInput('id', d.conversa_id);
  await bombear(f);
  pedidoDetalhe(d.conversa_id).flush(d);
  await bombear(f);
  return f;
}

function rotulos(f: ComponentFixture<unknown>): string[] {
  return Array.from(el(f).querySelectorAll<HTMLButtonElement>('button')).map(texto).filter((t) => t !== '');
}

function botao(f: ComponentFixture<unknown>, rotulo: string): HTMLButtonElement {
  const b = Array.from(el(f).querySelectorAll<HTMLButtonElement>('button')).find((x) => texto(x) === rotulo);
  if (!b) throw new Error(`botão "${rotulo}" não encontrado`);
  return b;
}

const postsEstado = () => http.match((r) => r.method === 'POST' && r.url === `${BASE}/conversas/10/estado`);
const avisos = () =>
  TestBed.inject(Avisos)
    .lista()
    .map((a) => `${a.tipo}|${a.mensagem}`);

describe('CA37.9 conversa do Atendimento: verbos e aviso de envio', () => {
  it('CA37.9 estado IA: "Assumir conversa" e Silenciar em "Mais ações"; sem "Devolver à IA"', async () => {
    const f = await abrir(detalhe({ estado: 'ia' }));
    const r = rotulos(f);
    expect(r).toContain('Assumir conversa');
    expect(r).toContain('Silenciar');
    expect(r).not.toContain('Devolver à IA');
    const silenciar = el(f).querySelector('button[data-acao="silenciar"]')!;
    expect(silenciar.closest('details')).not.toBeNull();
    expect(texto(silenciar.closest('details')!.querySelector('summary'))).toBe('Mais ações');
  });

  it('CA37.9 estado humano: "Devolver à IA" e Silenciar; sem "Assumir conversa"', async () => {
    const f = await abrir(detalhe({ estado: 'humano' }));
    const r = rotulos(f);
    expect(r).toContain('Devolver à IA');
    expect(r).toContain('Silenciar');
    expect(r).not.toContain('Assumir conversa');
  });

  it('CA37.9 estado silenciada: os dois verbos e nenhum Silenciar nem "Mais ações"', async () => {
    const f = await abrir(detalhe({ estado: 'silenciada' }));
    const r = rotulos(f);
    expect(r).toContain('Assumir conversa');
    expect(r).toContain('Devolver à IA');
    expect(r).not.toContain('Silenciar');
    expect(el(f).querySelector('details.atendimento-conversa__mais')).toBeNull();
  });

  it('CA37.9 em nenhum estado sobram os rótulos antigos "Passar para…"', async () => {
    for (const estado of ['ia', 'humano', 'silenciada'] as const) {
      const f = await abrir(detalhe({ estado }));
      expect(texto(el(f)), estado).not.toContain('Passar para o colaborador');
      expect(texto(el(f)), estado).not.toContain('Passar para a IA');
      f.destroy();
    }
  });

  it('CA37.9 "Assumir conversa" manda estado humano; "Devolver à IA" manda estado ia', async () => {
    let f = await abrir(detalhe({ estado: 'ia' }));
    botao(f, 'Assumir conversa').click();
    await bombear(f);
    let [p] = postsEstado();
    expect(p.request.body).toEqual({ estado: 'humano' });
    p.flush({});
    await bombear(f);
    http.match(() => true);
    f.destroy();
    f = await abrir(detalhe({ estado: 'humano' }));
    botao(f, 'Devolver à IA').click();
    await bombear(f);
    [p] = postsEstado();
    expect(p.request.body).toEqual({ estado: 'ia' });
    p.flush({});
    http.match(() => true);
  });

  it('CA37.9 contato bloqueado: Assumir e Devolver desabilitados com a dica', async () => {
    const f = await abrir(detalhe({ estado: 'silenciada', bloqueado: true }));
    for (const r of ['Assumir conversa', 'Devolver à IA']) {
      expect(botao(f, r).disabled, r).toBe(true);
      expect(botao(f, r).title, r).toBe('Desbloqueie o contato antes');
    }
  });

  it('CA37.9 quem só vê a conversa não tem nenhum botão de mudar estado', async () => {
    TestBed.inject(EuService).eu.set({
      tipo: 'usuario',
      id: 7,
      login: 'leitor',
      nome: 'Leitor',
      trocar_senha: false,
      permissoes: { atendimento_conversas: 'ver' },
    } as Eu);
    const f = await abrir(detalhe({ estado: 'ia' }));
    const r = rotulos(f);
    expect(r).not.toContain('Assumir conversa');
    expect(r).not.toContain('Devolver à IA');
    expect(r).not.toContain('Silenciar');
  });

  it('CA37.9 estado IA: o campo de envio mostra o aviso; humano e silenciada não', async () => {
    const aviso = (f: ComponentFixture<unknown>) => texto(el(f).querySelector('[data-envio-aviso-ia]'));
    let f = await abrir(detalhe({ estado: 'ia' }));
    expect(aviso(f)).toBe('Ao enviar, a IA para de responder nesta conversa');
    f.destroy();
    for (const estado of ['humano', 'silenciada'] as const) {
      f = await abrir(detalhe({ estado }));
      expect(el(f).querySelector('[data-envio-aviso-ia]'), estado).toBeNull();
      f.destroy();
    }
  });

  async function enviar(f: ComponentFixture<unknown>, status = 201): Promise<void> {
    const c = el(f).querySelector<HTMLTextAreaElement>('textarea#atendimento-envio-texto')!;
    c.value = 'Olá!';
    c.dispatchEvent(new Event('input'));
    await bombear(f, 1);
    el(f).querySelector<HTMLButtonElement>('form button[type="submit"]')!.click();
    await bombear(f);
    const r = http.expectOne((x) => x.method === 'POST' && x.url === `${BASE}/conversas/10/mensagens`);
    r.flush({ chave: r.request.body.chave, estado: 'enviado', mensagem: null }, { status, statusText: 'x' });
    await bombear(f);
  }

  it('CA37.9 enviar no estado IA: aviso de sucesso "A conversa passou para você"', async () => {
    const f = await abrir(detalhe({ estado: 'ia' }));
    await enviar(f);
    expect(avisos()).toContain('sucesso|Mensagem enviada. A conversa passou para você');
    http.match(() => true);
  });

  it('CA37.9 enviar no estado humano: só "Mensagem enviada."', async () => {
    const f = await abrir(detalhe({ estado: 'humano' }));
    await enviar(f);
    expect(avisos()).toContain('sucesso|Mensagem enviada.');
    expect(avisos().join('|')).not.toContain('passou para você');
    http.match(() => true);
  });

  it('CA37.9 envio recusado (502): nenhum aviso de "passou para você"', async () => {
    const f = await abrir(detalhe({ estado: 'ia' }));
    const c = el(f).querySelector<HTMLTextAreaElement>('textarea#atendimento-envio-texto')!;
    c.value = 'Olá!';
    c.dispatchEvent(new Event('input'));
    await bombear(f, 1);
    el(f).querySelector<HTMLButtonElement>('form button[type="submit"]')!.click();
    await bombear(f);
    http.expectOne((x) => x.method === 'POST').flush({ detail: 'nao_enviada' }, { status: 502, statusText: 'x' });
    await bombear(f);
    expect(avisos().join('|')).not.toContain('passou para você');
  });

  it('CA37.9 depois que a conversa vira humano (recarga), o aviso do estado IA some', async () => {
    const f = await abrir(detalhe({ estado: 'ia' }));
    vi.advanceTimersByTime(INTERVALO_ATENDIMENTO_MS);
    await bombear(f);
    pedidoDetalhe().flush(detalhe({ estado: 'humano' }));
    await bombear(f);
    expect(el(f).querySelector('[data-envio-aviso-ia]')).toBeNull();
  });
});

describe('CA37.4 conversa do Atendimento: silenciar conversa aguardando colaborador', () => {
  const aguardando = { aguardando_humano_desde: '2026-10-16T09:00:00' };

  it('CA37.4 humano aguardando: Silenciar pergunta; cancelar não chama a API e o estado não muda', async () => {
    const f = await abrir(detalhe({ estado: 'humano', ...aguardando }));
    botao(f, 'Silenciar').click();
    await bombear(f);
    expect(confirmacao.perguntas).toHaveLength(1);
    expect(confirmacao.perguntas[0].titulo).toBe('Silenciar conversa');
    expect(confirmacao.perguntas[0].perigo).toBe(true);
    confirmacao.responder(false);
    await bombear(f);
    expect(postsEstado()).toEqual([]);
    expect(botao(f, 'Silenciar').disabled).toBe(false);
  });

  it('CA37.4 humano aguardando: confirmar manda estado silenciada', async () => {
    const f = await abrir(detalhe({ estado: 'humano', ...aguardando }));
    botao(f, 'Silenciar').click();
    await bombear(f);
    confirmacao.responder(true);
    await bombear(f);
    const [p] = postsEstado();
    expect(p.request.body).toEqual({ estado: 'silenciada' });
    p.flush({});
    http.match(() => true);
  });

  it('CA37.4 conversa em IA (não aguarda ninguém): Silenciar vai direto, sem pergunta', async () => {
    const f = await abrir(detalhe({ estado: 'ia' }));
    botao(f, 'Silenciar').click();
    await bombear(f);
    expect(confirmacao.perguntar).not.toHaveBeenCalled();
    expect(postsEstado()).toHaveLength(1);
  });

  it('CA37.4 humano que não está aguardando: sem pergunta', async () => {
    const f = await abrir(detalhe({ estado: 'humano', aguardando_humano_desde: null }));
    botao(f, 'Silenciar').click();
    await bombear(f);
    expect(confirmacao.perguntar).not.toHaveBeenCalled();
    expect(postsEstado()).toHaveLength(1);
  });

  it('CA37.4 dois cliques e "sim" em todas as perguntas: sai um POST só', async () => {
    const f = await abrir(detalhe({ estado: 'humano', ...aguardando }));
    const b = botao(f, 'Silenciar');
    b.click();
    b.click();
    await bombear(f);
    const abertas = confirmacao.perguntas.length;
    for (let i = 0; i < abertas; i++) confirmacao.responder(true);
    await bombear(f);
    const posts = postsEstado();
    expect(posts).toHaveLength(1);
    expect(posts[0].request.body).toEqual({ estado: 'silenciada' });
    posts[0].flush({});
    http.match(() => true);
  });

  it('CA37.4 trocar de conversa com a pergunta aberta e responder "sim": não age em nenhuma das duas', async () => {
    const f = await abrir(detalhe({ estado: 'humano', ...aguardando }));
    botao(f, 'Silenciar').click();
    await bombear(f);
    f.componentRef.setInput('id', 11);
    await bombear(f);
    pedidoDetalhe(11).flush(detalhe({ conversa_id: 11, estado: 'ia' }));
    await bombear(f);
    confirmacao.responder(true);
    await bombear(f);
    expect(http.match((r) => r.method === 'POST')).toEqual([]);
  });
});

describe('CA37.2 conversa do Atendimento: Atualizado às e falha do polling', () => {
  const atualizado = (f: ComponentFixture<unknown>) => texto(el(f).querySelector('[data-atualizado]'));
  const semConexao = (f: ComponentFixture<unknown>) => texto(el(f).querySelector('[data-sem-conexao]'));

  async function tique(f: ComponentFixture<unknown>, quando: Date): Promise<void> {
    vi.setSystemTime(quando);
    vi.advanceTimersByTime(INTERVALO_ATENDIMENTO_MS);
    await bombear(f);
  }

  it('CA37.2 depois da carga mostra "Atualizado às HH:mm"', async () => {
    const f = await abrir();
    expect(atualizado(f)).toBe('Atualizado às 14:30');
  });

  it('CA37.2 falha do polling com a conversa na tela: "Sem conexão com o servidor desde HH:mm"; a conversa fica', async () => {
    const f = await abrir();
    await tique(f, new Date(2026, 9, 16, 14, 45, 0));
    pedidoDetalhe().flush(null, { status: 502, statusText: 'x' });
    await bombear(f);
    expect(semConexao(f)).toBe('Sem conexão com o servidor desde 14:45. Tentando de novo…');
    expect(el(f).querySelector('[data-atualizado]')).toBeNull();
    expect(texto(el(f))).toContain('Maria');
    expect(el(f).querySelector('[role="alert"]')).toBeNull();
  });

  it('CA37.2 falhas seguidas mantêm a primeira hora; a próxima que dá certo volta a "Atualizado às"', async () => {
    const f = await abrir();
    await tique(f, new Date(2026, 9, 16, 14, 45, 0));
    pedidoDetalhe().flush(null, { status: 0, statusText: 'x' });
    await bombear(f);
    await tique(f, new Date(2026, 9, 16, 15, 5, 0));
    pedidoDetalhe().flush(null, { status: 500, statusText: 'x' });
    await bombear(f);
    expect(semConexao(f)).toContain('desde 14:45');
    await tique(f, new Date(2026, 9, 16, 15, 20, 0));
    pedidoDetalhe().flush(detalhe());
    await bombear(f);
    expect(el(f).querySelector('[data-sem-conexao]')).toBeNull();
    expect(atualizado(f)).toBe('Atualizado às 15:20');
  });

  it('CA37.2 trocar de conversa zera o aviso de falha da anterior', async () => {
    const f = await abrir();
    await tique(f, new Date(2026, 9, 16, 14, 45, 0));
    pedidoDetalhe().flush(null, { status: 502, statusText: 'x' });
    await bombear(f);
    expect(semConexao(f)).not.toBe('');
    f.componentRef.setInput('id', 11);
    await bombear(f);
    pedidoDetalhe(11).flush(detalhe({ conversa_id: 11, nome: 'Outra' }));
    await bombear(f);
    expect(el(f).querySelector('[data-sem-conexao]')).toBeNull();
  });

  it('CA37.2 falha na primeira carga (nada na tela): erro da tela, sem alerta de conexão nem "Atualizado"', async () => {
    const f = TestBed.createComponent(AtendimentoConversaPage);
    f.componentRef.setInput('id', 10);
    await bombear(f);
    pedidoDetalhe().flush({ detail: 'caiu' }, { status: 500, statusText: 'x' });
    await bombear(f);
    expect(el(f).querySelector('[data-sem-conexao]')).toBeNull();
    expect(el(f).querySelector('[data-atualizado]')).toBeNull();
    expect(texto(el(f))).toContain('caiu');
  });
});
