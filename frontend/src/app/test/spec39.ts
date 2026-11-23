// Ajudantes dos testes da spec 39 (atendimento do dia a dia). Sem describe/it: os spec39-*.spec.ts importam daqui.
// API sempre simulada (HttpTestingController); dados sintéticos (example.com, telefones fictícios).
import { vi } from 'vitest';
import { Component, Provider, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { Routes, provideRouter, withComponentInputBinding } from '@angular/router';
import { provideSpartanHlm } from '@spartan-ng/helm/utils';
import { ConversaAtendimento, DetalheAtendimento, Eu, MensagemAtendimento } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { EuService } from '../core/eu.service';
import { StatusService } from '../core/status.service';

@Component({ template: '' })
export class VazioSpec39 {}

export const BASE = '/api/atendimento';
// 16/10/2026 14:30 na hora local do processo
export const AGORA = new Date(2026, 9, 16, 14, 30, 0);

export function conversaLista(id: number, extra: Partial<ConversaAtendimento> = {}): ConversaAtendimento {
  return {
    conversa_id: id,
    numero_id: 2,
    numero_apelido: 'Loja Centro',
    jid: `55119000000${String(id % 100).padStart(2, '0')}@example.com`,
    nome: `Maria Exemplo ${id}`,
    estado: 'ia',
    ultimo_cliente_em: '2026-10-16T09:00:00',
    ultimo_humano_em: null,
    ultima_mensagem_em: '2026-10-16T09:05:00',
    aguardando_humano_desde: null,
    bloqueado: false,
    ultima_mensagem: `Oi ${id}`,
    ...extra,
  };
}

export function mensagem(id: number, extra: Partial<MensagemAtendimento> = {}): MensagemAtendimento {
  return {
    id,
    papel: 'user',
    tipo: 'texto',
    texto: `mensagem ${id}`,
    autor_nome: null,
    criado_em: '2026-10-16T09:00:00',
    imagem: false,
    origem_envio: null,
    ...extra,
  } as MensagemAtendimento;
}

export function detalheConversa(extra: Partial<DetalheAtendimento> = {}): DetalheAtendimento {
  return {
    ...conversaLista(10),
    jid: '5542999990010@example.com',
    nome: 'Maria',
    mensagens: [],
    mensagens_anteriores: false,
    eventos: [],
    pedidos: [],
    motivo_transferencia: null,
    ...extra,
  } as DetalheAtendimento;
}

export const el = (f: ComponentFixture<unknown>): HTMLElement => f.nativeElement as HTMLElement;
export const texto = (e: Element | null | undefined): string => (e?.textContent ?? '').replace(/\s+/g, ' ').trim();

export async function bombear(f: ComponentFixture<unknown>, vezes = 3): Promise<void> {
  for (let i = 0; i < vezes; i++) {
    f.detectChanges();
    await new Promise((r) => setTimeout(r, 0));
  }
  f.detectChanges();
}

export function botaoPorTexto(f: ComponentFixture<unknown>, rotulo: string): HTMLButtonElement | null {
  return Array.from(el(f).querySelectorAll<HTMLButtonElement>('button')).find((b) => texto(b) === rotulo) ?? null;
}

export interface OpcoesBed {
  rotas?: Routes;
  extra?: Provider[];
  // Date, setInterval e clearInterval falsos (polling); o resto do tempo é real
  relogio?: boolean;
}

// Chamar no beforeEach. Devolve o controlador de HTTP simulado.
export function prepararBed(opcoes: OpcoesBed = {}): HttpTestingController {
  if (opcoes.relogio !== false) {
    vi.useFakeTimers({ toFake: ['Date', 'setInterval', 'clearInterval'] });
    vi.setSystemTime(AGORA);
  }
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [
      provideRouter(opcoes.rotas ?? [{ path: '**', component: VazioSpec39 }], withComponentInputBinding()),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      provideSpartanHlm(),
      { provide: StatusService, useValue: { status: signal(null), erro: signal(false), atualizar: () => undefined } },
      ...(opcoes.extra ?? []),
    ],
  });
  const http = TestBed.inject(HttpTestingController);
  TestBed.inject(EuService).definirMaster();
  return http;
}

// Chamar no afterEach.
export function limparBed(): void {
  vi.useRealTimers();
  vi.restoreAllMocks();
  localStorage.clear();
}

// A sessão de um usuário com as permissões dadas (o padrão do ajudante é o master, que pode tudo).
export function comoUsuario(permissoes: Eu['permissoes']): void {
  TestBed.inject(EuService).eu.set({
    tipo: 'usuario',
    id: 7,
    login: 'maria.e',
    nome: 'Maria Exemplo',
    trocar_senha: false,
    permissoes,
  });
}

export function expectGet(http: HttpTestingController, url: string): TestRequest {
  return http.expectOne((r) => r.method === 'GET' && r.url === url);
}

// Lido do disco em tempo de execução (o vitest roda em Node), como spec38-css.spec.ts.
export async function lerArquivo(relativo: string): Promise<string> {
  const modFs = 'node:fs';
  const modPath = 'node:path';
  const fs = (await import(/* @vite-ignore */ modFs)) as {
    readFileSync(p: string, enc: string): string;
    existsSync(p: string): boolean;
  };
  const path = (await import(/* @vite-ignore */ modPath)) as { resolve(...p: string[]): string };
  const cwd = (globalThis as unknown as { process: { cwd(): string } }).process.cwd();
  const achado = [path.resolve(cwd, relativo), path.resolve(cwd, 'frontend', relativo)].find((c) => fs.existsSync(c));
  if (!achado) throw new Error(`${relativo} não encontrado a partir de ${cwd}`);
  return fs.readFileSync(achado, 'utf8');
}
