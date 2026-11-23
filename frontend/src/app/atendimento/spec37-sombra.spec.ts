// Spec 37, CA37.3 na Sombra: a nota digitada e ainda não gravada pede confirmação ao sair da tela.
// API simulada (HttpTestingController); a confirmação é um dublê; dados sintéticos.
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { provideSpartanHlm } from '@spartan-ng/helm/utils';
import { Observable, Subject, isObservable } from 'rxjs';
import { Numero, ResumoSugestoes, Sugestao } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { EuService } from '../core/eu.service';
import { Confirmacao, PerguntaConfirmacao } from '../shared/confirmacao';
import { alteracoesPendentesGuard } from '../shared/alteracoes-pendentes.guard';
import { SombraPage } from './sombra.page';
import { FILTRO_SOMBRA_VAZIO, SombraService } from './sombra.service';
import { routes } from '../app.routes';

@Component({ template: '' })
class Vazio {}

const BASE = '/api/atendimento/sugestoes';

function sugestao(id: number, extra: Partial<Sugestao> = {}): Sugestao {
  return {
    id,
    conversa_id: 100 + id,
    numero_id: 2,
    numero_apelido: 'Loja Exemplo',
    nome_cliente: 'Ana Exemplo',
    telefone: '5511900000001',
    mensagens_cliente: ['Oi, quero saber do meu pedido'],
    acao: 'responder',
    mensagens: ['Olá! Já vejo isso para você.'],
    motivo: null,
    mensagem_cliente: null,
    erro: null,
    http_status: 200,
    duracao_ms: 1200,
    provedor: 'empresa',
    iniciado_em: '2026-10-16T14:30:00',
    concluido_em: '2026-10-16T14:30:01',
    resposta_atendente: 'Já te respondo, Ana.',
    respondida_em: '2026-10-16T14:35:00',
    avaliacao: null,
    avaliacao_nota: null,
    ...extra,
  } as Sugestao;
}

const RESUMO: ResumoSugestoes = {
  total: 2, responder: 2, nao_responder: 0, transferir: 0, falhas: 0, avaliadas: 0, boa: 0, aceitavel: 0, ruim: 0, duracao_media_ms: 1200,
} as ResumoSugestoes;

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
  TestBed.inject(SombraService).filtro.set(FILTRO_SOMBRA_VAZIO);
  TestBed.inject(EuService).definirMaster();
});

afterEach(() => {
  vi.restoreAllMocks();
  localStorage.clear();
});

const el = (f: ComponentFixture<unknown>) => f.nativeElement as HTMLElement;

async function bombear(f: ComponentFixture<unknown>, vezes = 3): Promise<void> {
  for (let i = 0; i < vezes; i++) {
    f.detectChanges();
    await new Promise((r) => setTimeout(r, 0));
  }
  f.detectChanges();
}

async function abrir(lista: Sugestao[] = [sugestao(1), sugestao(2)]): Promise<ComponentFixture<SombraPage>> {
  const f = TestBed.createComponent(SombraPage);
  await bombear(f);
  http.match((x) => x.url === '/api/numeros').forEach((x) => x.flush([] as Numero[]));
  http.expectOne((r) => r.method === 'GET' && r.url === BASE).flush(lista);
  http.expectOne((r) => r.method === 'GET' && r.url === `${BASE}/resumo`).flush(RESUMO);
  await bombear(f);
  return f;
}

async function digitarNota(f: ComponentFixture<unknown>, id: number, valor: string): Promise<void> {
  const c = el(f).querySelector<HTMLTextAreaElement | HTMLInputElement>(`#sugestao-${id}-nota`)!;
  expect(c).not.toBeNull();
  c.value = valor;
  c.dispatchEvent(new Event('input'));
  await bombear(f, 1);
}

function guard(f: ComponentFixture<SombraPage>): unknown {
  return TestBed.runInInjectionContext(() =>
    alteracoesPendentesGuard(f.componentInstance, {} as never, {} as never, { url: '/numeros' } as never),
  );
}

describe('CA37.3 Sombra: nota não gravada', () => {
  it('CA37.3 sem nota digitada: sem pendência e o guard deixa sair', async () => {
    const f = await abrir();
    expect(f.componentInstance.alteracoesPendentes()).toBe(false);
    expect(guard(f)).toBe(true);
    expect(confirmacao.perguntar).not.toHaveBeenCalled();
  });

  it('CA37.3 nota digitada: pendente; o guard pergunta; "Continuar editando" mantém, "Descartar e sair" libera', async () => {
    const f = await abrir();
    await digitarNota(f, 1, 'Resposta boa, faltou o prazo');
    expect(f.componentInstance.alteracoesPendentes()).toBe(true);
    const r = guard(f);
    expect(isObservable(r)).toBe(true);
    const valores: boolean[] = [];
    (r as Observable<boolean>).subscribe((v) => valores.push(v));
    expect(confirmacao.perguntas.at(-1)?.titulo).toBe('Descartar alterações?');
    confirmacao.responder(false);
    expect(valores).toEqual([false]);
    const r2 = guard(f) as Observable<boolean>;
    r2.subscribe((v) => valores.push(v));
    confirmacao.responder(true);
    expect(valores).toEqual([false, true]);
  });

  it('CA37.3 nota só com espaços não conta (o servidor apara)', async () => {
    const f = await abrir();
    await digitarNota(f, 1, '    \n  ');
    expect(f.componentInstance.alteracoesPendentes()).toBe(false);
    expect(guard(f)).toBe(true);
  });

  it('CA37.3 apagar o que foi digitado desfaz a pendência', async () => {
    const f = await abrir();
    await digitarNota(f, 2, 'rascunho');
    expect(f.componentInstance.alteracoesPendentes()).toBe(true);
    await digitarNota(f, 2, '');
    expect(f.componentInstance.alteracoesPendentes()).toBe(false);
  });

  it('CA37.3 nota igual à já gravada não conta', async () => {
    const f = await abrir([sugestao(1, { avaliacao: 'boa', avaliacao_nota: 'Ótima' }), sugestao(2)]);
    await digitarNota(f, 1, 'Ótima');
    expect(f.componentInstance.alteracoesPendentes()).toBe(false);
    await digitarNota(f, 1, 'Ótima, mas demorou');
    expect(f.componentInstance.alteracoesPendentes()).toBe(true);
  });

  it('CA37.3 depois de gravar a nota (avaliação + nota) a pendência some e o guard não pergunta', async () => {
    const f = await abrir([sugestao(1, { avaliacao: 'boa', avaliacao_nota: null }), sugestao(2)]);
    await digitarNota(f, 1, 'Faltou o prazo');
    expect(f.componentInstance.alteracoesPendentes()).toBe(true);
    el(f).querySelector<HTMLButtonElement>('[data-acao="salvar-nota"]')!.click();
    await bombear(f);
    const put: TestRequest = http.expectOne((r) => r.method !== 'GET' && r.url.startsWith(BASE));
    put.flush(sugestao(1, { avaliacao: 'boa', avaliacao_nota: 'Faltou o prazo' }));
    await bombear(f);
    expect(f.componentInstance.alteracoesPendentes()).toBe(false);
    expect(guard(f)).toBe(true);
    expect(confirmacao.perguntar).not.toHaveBeenCalled();
  });

  it('CA37.3 gravar com erro (500) mantém a pendência', async () => {
    const f = await abrir([sugestao(1, { avaliacao: 'boa', avaliacao_nota: null }), sugestao(2)]);
    await digitarNota(f, 1, 'Faltou o prazo');
    el(f).querySelector<HTMLButtonElement>('[data-acao="salvar-nota"]')!.click();
    await bombear(f);
    http.expectOne((r) => r.method !== 'GET' && r.url.startsWith(BASE)).flush({ detail: 'x' }, { status: 500, statusText: 'x' });
    await bombear(f);
    expect(f.componentInstance.alteracoesPendentes()).toBe(true);
  });

  it('CA37.3 a rota do Modo sombra usa o guard de alterações pendentes', () => {
    const rota = routes.flatMap((r) => [r, ...(r.children ?? [])]).find((r) => r.path === 'atendimento/sombra');
    expect(rota?.canDeactivate).toContain(alteracoesPendentesGuard);
  });
});
