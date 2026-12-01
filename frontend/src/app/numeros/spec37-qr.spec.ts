// Spec 37, CA37.8: no ATENDIMENTO, a janela do QR que conectou fica aberta com o próximo passo ("Conectado." e,
// se o número está desligado, "O número começa desligado…") e o botão "Configurar o atendimento", que leva a
// /atendimento/numeros/:id. No PESSOAL, o texto e o botão não aparecem e a janela fecha sozinha. API
// simulada e relógio falso; só dados sintéticos.
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { CONTEXTO_JANELA, JanelaRef } from '../atendimento/dialogo/janela-modal';
import { Numero, Status } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { EuService } from '../core/eu.service';
import { StatusService } from '../core/status.service';
import { Avisos } from '../shared/avisos';
import { ContextoQr, INTERVALO_QR_MS, QrDialog } from './qr.dialog';

@Component({ template: '' })
class Vazio {}

const FRASE_DESLIGADO = 'Conectado. O número começa desligado: a IA não responde até você escolher o modo.';

function numero(): Numero {
  return {
    id: 4,
    instancia: 'atend-joao',
    apelido: 'João - Vendas',
    telefone: null,
    status: 'conectando',
    status_em: null,
    principal: false,
    ativo: true,
    destino_padrao: null,
    conversas: 0,
  };
}

let http: HttpTestingController;
let ref: { fechar: ReturnType<typeof vi.fn> };
let permissoes: Set<string>;
let perfil = signal<Status | null>(null);

function status(p: 'ATENDIMENTO' | 'PESSOAL' | null): Status | null {
  return p === null ? null : ({ evolution: { estado: 'open' }, conversas: { total: 0, autorizadas: 0, pendentes: 0 }, ultima_mensagem_em: null, perfil: p } as Status);
}

function montar(p: 'ATENDIMENTO' | 'PESSOAL' | null, contexto: ContextoQr, pode: string[]): ComponentFixture<QrDialog> {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  ref = { fechar: vi.fn() };
  permissoes = new Set(pode);
  perfil = signal(status(p));
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: '**', component: Vazio }]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      { provide: JanelaRef, useValue: ref },
      { provide: CONTEXTO_JANELA, useValue: contexto },
      { provide: StatusService, useValue: { status: perfil, erro: signal(false), atualizar: vi.fn() } },
      { provide: EuService, useValue: { pode: (f: string) => permissoes.has(f) } },
    ],
  });
  http = TestBed.inject(HttpTestingController);
  const f = TestBed.createComponent(QrDialog);
  f.detectChanges();
  return f;
}

const el = (f: ComponentFixture<unknown>) => f.nativeElement as HTMLElement;
const texto = (e: Element | null | undefined) => (e?.textContent ?? '').replace(/\s+/g, ' ').trim();
const passo = (f: ComponentFixture<unknown>) => el(f).querySelector('[data-proximo-passo]');
const configurar = (f: ComponentFixture<unknown>) => el(f).querySelector<HTMLButtonElement>('[data-configurar-atendimento]');

function tique(f: ComponentFixture<unknown>): void {
  vi.advanceTimersByTime(INTERVALO_QR_MS);
  f.detectChanges();
}

// Leva o diálogo até "conectado": o /qr diz conectado e o /status devolve o telefone
function conectar(f: ComponentFixture<unknown>, telefone: string | null = '5511900000001'): void {
  tique(f);
  http.expectOne((r: { method: string; url: string }) => r.method === 'GET' && r.url === '/api/numeros/4/qr').flush({ status: 'conectado', qr: null });
  f.detectChanges();
  http.expectOne('/api/numeros/4/status').flush({ status: 'conectado', telefone, status_em: null });
  f.detectChanges();
}

const PODE_CONFIGURAR = ['atendimento_conversas', 'atendimento_config'];

beforeEach(() => {
  vi.useFakeTimers();
});

afterEach(() => {
  vi.useRealTimers();
  vi.restoreAllMocks();
  localStorage.clear();
});

describe('CA37.8 janela do QR: próximo passo depois de conectar', () => {
  it('CA37.8 ATENDIMENTO, número desligado: a janela fica aberta com a frase da D6 e o botão', () => {
    const f = montar('ATENDIMENTO', { numero: numero(), qr: null, desligado: true }, PODE_CONFIGURAR);
    conectar(f);
    expect(ref.fechar).not.toHaveBeenCalled();
    expect(texto(passo(f))).toBe(FRASE_DESLIGADO);
    expect(texto(configurar(f))).toBe('Configurar o atendimento');
  });

  it('CA37.8 ATENDIMENTO, número que não está desligado: só "Conectado." (sem a frase do desligado), com o botão', () => {
    const f = montar('ATENDIMENTO', { numero: numero(), qr: null, desligado: false }, PODE_CONFIGURAR);
    conectar(f);
    expect(texto(passo(f))).toBe('Conectado.');
    expect(texto(el(f))).not.toContain('começa desligado');
    expect(configurar(f)).not.toBeNull();
  });

  it('CA37.8 contexto sem o campo `desligado` conta como não desligado', () => {
    const f = montar('ATENDIMENTO', { numero: numero(), qr: null }, PODE_CONFIGURAR);
    conectar(f);
    expect(texto(passo(f))).toBe('Conectado.');
  });

  it('CA37.8 o botão leva à página do número (/numeros/:id, Spec 38) e fecha a janela com "conectado"', () => {
    const f = montar('ATENDIMENTO', { numero: numero(), qr: null, desligado: true }, PODE_CONFIGURAR);
    const nav = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    conectar(f);
    configurar(f)!.click();
    expect(nav).toHaveBeenCalledWith(['/numeros', 4]);
    expect(ref.fechar).toHaveBeenCalledWith('conectado');
  });

  it('CA37.8 sem permissão de abrir a config (só Conversas, sem Config nem Bloqueios): o texto aparece, o botão não', () => {
    const f = montar('ATENDIMENTO', { numero: numero(), qr: null, desligado: true }, ['atendimento_conversas']);
    conectar(f);
    expect(passo(f)).not.toBeNull();
    expect(configurar(f)).toBeNull();
  });

  it('CA37.8 sem a função de Conversas do atendimento: nada de botão', () => {
    const f = montar('ATENDIMENTO', { numero: numero(), qr: null, desligado: true }, ['atendimento_config']);
    conectar(f);
    expect(configurar(f)).toBeNull();
  });

  it('CA37.8 com Bloqueios (em vez de Config) o botão aparece', () => {
    const f = montar('ATENDIMENTO', { numero: numero(), qr: null, desligado: true }, ['atendimento_conversas', 'atendimento_bloqueios']);
    conectar(f);
    expect(configurar(f)).not.toBeNull();
  });

  it('CA37.8 PESSOAL: a janela fecha sozinha com "conectado", sem texto nem botão', () => {
    const f = montar('PESSOAL', { numero: numero(), qr: null, desligado: true }, PODE_CONFIGURAR);
    conectar(f);
    expect(ref.fechar).toHaveBeenCalledWith('conectado');
    expect(passo(f)).toBeNull();
    expect(configurar(f)).toBeNull();
    expect(texto(el(f))).not.toContain('começa desligado');
  });

  it('CA37.8 perfil desconhecido (status ainda não chegou): se comporta como PESSOAL, fecha sozinha', () => {
    const f = montar(null, { numero: numero(), qr: null, desligado: true }, PODE_CONFIGURAR);
    conectar(f);
    expect(ref.fechar).toHaveBeenCalledWith('conectado');
    expect(configurar(f)).toBeNull();
  });

  it('CA37.8 o aviso de sucesso com o telefone aparece mesmo com a janela aberta', () => {
    const f = montar('ATENDIMENTO', { numero: numero(), qr: null, desligado: true }, PODE_CONFIGURAR);
    conectar(f, '5511900000001');
    const avisos = TestBed.inject(Avisos).lista().map((a) => `${a.tipo}|${a.mensagem}`);
    expect(avisos).toContain('sucesso|João - Vendas conectado: (11) 90000-0001.');
  });

  it('CA37.8 /status falha depois de conectar: ainda mostra o próximo passo, sem telefone', () => {
    const f = montar('ATENDIMENTO', { numero: numero(), qr: null, desligado: true }, PODE_CONFIGURAR);
    tique(f);
    http.expectOne((r) => r.url === '/api/numeros/4/qr').flush({ status: 'conectado', qr: null });
    f.detectChanges();
    http.expectOne('/api/numeros/4/status').flush({ detail: 'x' }, { status: 500, statusText: 'x' });
    f.detectChanges();
    expect(texto(passo(f))).toBe(FRASE_DESLIGADO);
    expect(ref.fechar).not.toHaveBeenCalled();
  });

  it('CA37.8 "Fechar" depois de conectar devolve "conectado"; antes de conectar devolve undefined', () => {
    let f = montar('ATENDIMENTO', { numero: numero(), qr: null, desligado: true }, PODE_CONFIGURAR);
    Array.from(el(f).querySelectorAll<HTMLButtonElement>('button')).find((b) => texto(b) === 'Fechar')!.click();
    expect(ref.fechar).toHaveBeenCalledWith(undefined);
    f.destroy();
    TestBed.resetTestingModule();
    f = montar('ATENDIMENTO', { numero: numero(), qr: null, desligado: true }, PODE_CONFIGURAR);
    conectar(f);
    Array.from(el(f).querySelectorAll<HTMLButtonElement>('button')).find((b) => texto(b) === 'Fechar')!.click();
    expect(ref.fechar).toHaveBeenCalledWith('conectado');
  });

  it('CA37.8 depois de conectar o polling do QR para (nenhum /qr novo)', () => {
    const f = montar('ATENDIMENTO', { numero: numero(), qr: null, desligado: true }, PODE_CONFIGURAR);
    conectar(f);
    tique(f);
    tique(f);
    http.expectNone((r: TestRequest['request']) => r.url.endsWith('/qr'));
  });

  it('CA37.8 antes de conectar (QR na tela) nem o texto nem o botão existem', () => {
    const f = montar('ATENDIMENTO', { numero: numero(), qr: { base64: 'data:image/png;base64,AAAA', expira_em: 'x' }, desligado: true }, PODE_CONFIGURAR);
    expect(passo(f)).toBeNull();
    expect(configurar(f)).toBeNull();
  });
});
