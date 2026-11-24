// QA da spec 06 (painel): ataques ao "Devolver à IA" e à lista de pedidos reais no detalhe da
// conversa. API sempre simulada (HttpTestingController); nada de backend de verdade.
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { provideSpartanHlm } from '@spartan-ng/helm/utils';
import { DetalheAtendimento, PedidoReal } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { Avisos } from '../shared/avisos';
import { Confirmacao } from '../shared/confirmacao';
import { AtendimentoConversaPage } from './atendimento-conversa.page';

@Component({ template: '' })
class Vazio {}

const BASE = '/api/atendimento';

function pedido(id: number, extra: Partial<PedidoReal> = {}): PedidoReal {
  return {
    id,
    iniciado_em: '2026-10-16T09:10:00',
    concluido_em: '2026-10-16T09:10:04',
    acao: 'responder',
    mensagens: ['Oi!'],
    motivo: null,
    mensagem_cliente: null,
    erro: null,
    http_status: 200,
    duracao_ms: 4000,
    enviadas: 1,
    descartada_motivo: null,
    ...extra,
  };
}

function detalhe(extra: Partial<DetalheAtendimento> = {}): DetalheAtendimento {
  return {
    conversa_id: 10,
    numero_id: 2,
    numero_apelido: 'João - Vendas',
    jid: '5542999990010@s.whatsapp.net',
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

let http: HttpTestingController;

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

function linhasDePedido(f: ComponentFixture<unknown>): string[] {
  return Array.from(el(f).querySelectorAll('table[aria-label="Respostas da IA"] tbody tr')).map(texto);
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
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: '**', component: Vazio }]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      provideSpartanHlm(),
      { provide: Confirmacao, useValue: { perguntar: vi.fn() } },
    ],
  });
  http = TestBed.inject(HttpTestingController);
});

afterEach(() => {
  vi.restoreAllMocks();
  localStorage.clear();
});

describe('QA spec 06: Devolver à IA', () => {
  it('cliques repetidos mandam um POST só, e nada enquanto ele não volta', async () => {
    const f = await abrir();
    const b = botao(f, 'Devolver à IA');
    b.click();
    b.click();
    await bombear(f);
    b.click();
    await bombear(f);
    const posts = http.match((r) => r.method === 'POST' && r.url === `${BASE}/conversas/10/estado`);
    expect(posts.length).toBe(1);
    expect(botao(f, 'Devolver à IA').disabled).toBe(true);
    posts[0].flush(detalhe({ estado: 'ia' }));
    await bombear(f);
    f.destroy();
  });

  it('409 do servidor (contato bloqueado depois de abrir a tela): erro na tela, botão volta', async () => {
    const f = await abrir();
    botao(f, 'Devolver à IA').click();
    await bombear(f);
    http
      .expectOne((r) => r.method === 'POST' && r.url === `${BASE}/conversas/10/estado`)
      .flush(
        { detail: 'contato bloqueado neste número: desbloqueie antes de mudar o estado' },
        { status: 409, statusText: 'Conflict' },
      );
    await bombear(f);
    expect(avisos().some((a) => a.startsWith('erro|'))).toBe(true);
    expect(avisos().join(' ')).toContain('desbloqueie antes');
    expect(botao(f, 'Devolver à IA').disabled).toBe(false);
    f.destroy();
  });

  it('500 / rede fora: erro na tela em vez de travar', async () => {
    const f = await abrir();
    botao(f, 'Devolver à IA').click();
    await bombear(f);
    http
      .expectOne((r) => r.method === 'POST' && r.url === `${BASE}/conversas/10/estado`)
      .error(new ProgressEvent('error'));
    await bombear(f);
    expect(avisos().some((a) => a.startsWith('erro|'))).toBe(true);
    expect(botao(f, 'Devolver à IA').disabled).toBe(false);
    f.destroy();
  });

  it('401 no POST: limpa o token e vai para o login', async () => {
    const router = TestBed.inject(Router);
    const nav = vi.spyOn(router, 'navigate');
    const f = await abrir();
    botao(f, 'Devolver à IA').click();
    await bombear(f);
    http
      .expectOne((r) => r.method === 'POST' && r.url === `${BASE}/conversas/10/estado`)
      .flush({ detail: 'token expirado' }, { status: 401, statusText: 'Unauthorized' });
    await bombear(f);
    expect(localStorage.getItem('assistente.token')).toBeNull();
    expect(nav).toHaveBeenCalledWith(['/login'], expect.objectContaining({ queryParams: expect.objectContaining({ motivo: 'sessao' }) }));
    f.destroy();
  });

  it('aguardando um atendente com estado já devolvido à IA (dados inconsistentes): sem aviso', async () => {
    const f = await abrir(detalhe({ estado: 'ia', aguardando_humano_desde: '2026-10-16T09:05:00' }));
    expect(el(f).querySelector('#aguardando-humano')).toBeNull();
    f.destroy();
  });
});

describe('QA spec 06: pedidos reais no detalhe', () => {
  it('transferência com envio falhando: "nada enviado" e o descarte', async () => {
    const f = await abrir(
      detalhe({
        pedidos: [pedido(1, { acao: 'transferir', mensagens: [], motivo: 'cancelar', enviadas: 0, descartada_motivo: 'erro_envio' })],
      }),
    );
    const [linha] = linhasDePedido(f);
    expect(linha).toContain('Transferir: nada enviado');
    expect(linha).toContain('Descartada: falha no envio pelo WhatsApp');
    f.destroy();
  });

  it('interrompido e nenhuma mensagem enviada de 3: as três marcadas como não enviadas', async () => {
    const f = await abrir(
      detalhe({ pedidos: [pedido(1, { mensagens: ['a', 'b', 'c'], enviadas: 0, descartada_motivo: 'interrompido' })] }),
    );
    const [linha] = linhasDePedido(f);
    expect(linha).toContain('Responder: 0 de 3 mensagem(ns) enviada(s)');
    expect((linha.match(/\(não enviada\)/g) ?? []).length).toBe(3);
    expect(linha).toContain('o sistema reiniciou antes do envio');
    f.destroy();
  });

  it('o motivo do "responder" não é mostrado como se fosse mensagem ao cliente', async () => {
    const f = await abrir(detalhe({ pedidos: [pedido(1, { motivo: 'MOTIVO-INTERNO' })] }));
    const [linha] = linhasDePedido(f);
    expect(linha).not.toContain('MOTIVO-INTERNO');
    f.destroy();
  });

  it('mensagens com emoji, RTL e texto enorme não quebram a lista', async () => {
    const enorme = 'x'.repeat(4000);
    const f = await abrir(
      detalhe({ pedidos: [pedido(1, { mensagens: ['مرحبا 👩‍👩‍👧', enorme, '‮abc'], enviadas: 3 })] }),
    );
    const [linha] = linhasDePedido(f);
    expect(linha).toContain('مرحبا 👩‍👩‍👧');
    expect(linha).toContain(enorme);
    expect(linha).not.toContain('(não enviada)');
    f.destroy();
  });

  it('pedido ainda em aberto (sem ação nem erro): "Aguardando a empresa"', async () => {
    const f = await abrir(
      detalhe({ pedidos: [pedido(1, { acao: null, mensagens: [], concluido_em: null, http_status: null, enviadas: 0 })] }),
    );
    expect(linhasDePedido(f)[0]).toContain('Aguardando a empresa');
    f.destroy();
  });
});
