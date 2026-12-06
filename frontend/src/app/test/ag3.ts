// Ajudantes dos testes da spec AG3 (calendário da agenda). Sem describe/it: os spec-ag3-*.spec.ts importam daqui.
// API sempre simulada (HttpTestingController); dados sintéticos; a agenda de teste está em America/Manaus (UTC-4).
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { Eu } from '../core/api';
import { EuService } from '../core/eu.service';
import { Confirmacao } from '../shared/confirmacao';
import { BloqueioOut, CalendarioDaAgenda, CompromissoOut, RecursoDoCalendario } from '../cliente/agenda/agenda.tipos';
import { AgendaPage } from '../cliente/agenda/agenda.page';
import { PAINEL_DE_OPERACAO, PainelDoCliente, PainelDoClienteService } from '../cliente/painel-do-cliente.service';
import { ConfirmacaoFalsa } from './ag2';
import { estabilizar, usuario } from './spec40';

export { estabilizar, texto } from './spec40';
export { ConfirmacaoFalsa } from './ag2';

@Component({ selector: 'app-vazio-ag3', template: '' })
class Vazio {}

export const BASE = '/api/cliente/agenda';
export const HOJE = '2026-12-10';
export const FUSO = 'America/Manaus';

export const EXPEDIENTE_AG3 = {
  seg: [['09:00', '18:00']],
  ter: [['09:00', '18:00']],
  qua: [['09:00', '18:00']],
  qui: [['09:00', '18:00']],
  sex: [['09:00', '18:00']],
  sab: [],
  dom: [],
};

export function recursoCal(parte: Partial<RecursoDoCalendario> = {}): RecursoDoCalendario {
  return { id: 1, tipo: 'profissional', nome: 'Carla', ordem: 0, expediente: null, ...parte };
}

export function calendario(parte: Partial<CalendarioDaAgenda> = {}, agenda: Partial<CalendarioDaAgenda['agenda']> = {}): CalendarioDaAgenda {
  return {
    agenda: { fuso: FUSO, ativa: true, modo_ia: 'marca', passo_min: 30, expediente: EXPEDIENTE_AG3 as never, ...agenda },
    recursos: [recursoCal(), recursoCal({ id: 2, nome: 'Davi', ordem: 1 })],
    servicos: [
      { id: 10, nome: 'Limpeza de pele', duracao_min: 60, recurso_ids: [1, 2] },
      { id: 11, nome: 'Design de sobrancelha', duracao_min: 30, recurso_ids: [1] },
    ],
    pode_configurar: true,
    pode_avisar_contato: true,
    pode_abrir_conversa: true,
    hoje: HOJE,
    ...parte,
  };
}

// Um compromisso das 15:00 às 16:00 do dia de hoje, marcado pelo painel com a Carla
export function comp(parte: Partial<CompromissoOut> = {}): CompromissoOut {
  const id = parte.id ?? 1;
  return {
    id,
    inicio: `${HOJE}T15:00:00-04:00`,
    fim: `${HOJE}T16:00:00-04:00`,
    data_local: HOJE,
    hora_local: '15:00',
    hora_fim_local: '16:00',
    situacao: 'marcado',
    origem: 'painel',
    encaixe: false,
    servico: { id: 10, nome: 'Limpeza de pele' },
    titulo: null,
    contato: { nome: 'Ana', telefone: null, conversa_id: null },
    recursos: [{ id: 1, tipo: 'profissional', nome: 'Carla' }],
    observacao: null,
    pendente_ate: null,
    acoes: ['confirmar', 'mover', 'cancelar'],
    ...parte,
  };
}

export function bloq(parte: Partial<BloqueioOut> = {}): BloqueioOut {
  return { id: 1, recurso_id: 1, inicio: `${HOJE}T10:00:00-04:00`, fim: `${HOJE}T12:00:00-04:00`, motivo: 'Reunião', origem: 'painel', ...parte };
}

export const PAINEL_AG3: PainelDoCliente = {
  ...PAINEL_DE_OPERACAO,
  modo: 'cliente',
  cliente: { nome: 'Negócio Exemplo', nome_exibicao: null, tem_logo: false },
  responsavel: true,
  menu: ['inicio', 'conversas', 'configurar', 'agenda', 'whatsapp', 'conta'],
};

export function eu(permissoes: Eu['permissoes'] = { agenda: 'editar', atendimento_conversas: 'ver', cliente_config: 'editar' }): Eu {
  return usuario(permissoes, 'ATENDIMENTO');
}

export interface Preparo {
  eu?: Eu | null;
  painel?: PainelDoCliente;
}

// Os diálogos usam <dialog> nativo; o jsdom não implementa showModal/close
export function simularDialogo(): () => void {
  const proto = HTMLDialogElement.prototype as unknown as Record<string, unknown>;
  const antes = { showModal: proto['showModal'], close: proto['close'] };
  proto['showModal'] = function (this: HTMLDialogElement) {
    this.setAttribute('open', '');
  };
  proto['close'] = function (this: HTMLDialogElement) {
    this.removeAttribute('open');
  };
  return () => {
    proto['showModal'] = antes.showModal;
    proto['close'] = antes.close;
  };
}

export function preparar(o: Preparo = {}): { http: HttpTestingController; confirmacao: ConfirmacaoFalsa } {
  TestBed.resetTestingModule();
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  const confirmacao = new ConfirmacaoFalsa();
  TestBed.configureTestingModule({
    providers: [provideRouter([{ path: '**', component: Vazio }]), provideHttpClient(), provideHttpClientTesting(), { provide: Confirmacao, useValue: confirmacao }],
  });
  TestBed.inject(PainelDoClienteService).painel.set(o.painel ?? PAINEL_AG3);
  if (o.eu !== null) TestBed.inject(EuService).eu.set(o.eu ?? eu());
  return { http: TestBed.inject(HttpTestingController), confirmacao };
}

export interface Tela {
  fixture: ComponentFixture<AgendaPage>;
  el: HTMLElement;
  http: HttpTestingController;
  confirmacao: ConfirmacaoFalsa;
}

export interface Abrir extends Preparo {
  url?: string;
  calendario?: CalendarioDaAgenda | { status: number; corpo?: unknown };
  compromissos?: CompromissoOut[];
  bloqueios?: BloqueioOut[];
  // Deixa as leituras do período pendentes (o teste as responde com servirPeriodo)
  semPeriodo?: boolean;
}

// As leituras do período (compromissos e bloqueios) que estão pendentes
export function leituras(http: HttpTestingController): { compromissos: TestRequest[]; bloqueios: TestRequest[] } {
  return {
    compromissos: http.match((r) => r.url === `${BASE}/compromissos` && r.method === 'GET'),
    bloqueios: http.match((r) => r.url === `${BASE}/bloqueios` && r.method === 'GET'),
  };
}

export async function servirPeriodo(t: Pick<Tela, 'fixture' | 'http'>, compromissos: CompromissoOut[], bloqueios: BloqueioOut[] = []): Promise<TestRequest[]> {
  await estabilizar(t.fixture, 2);
  const l = leituras(t.http);
  l.compromissos.forEach((r) => r.flush(compromissos));
  l.bloqueios.forEach((r) => r.flush(bloqueios));
  await estabilizar(t.fixture, 3);
  return l.compromissos;
}

export async function abrirAgenda(o: Abrir = {}): Promise<Tela> {
  const { http, confirmacao } = preparar(o);
  await TestBed.inject(Router).navigateByUrl(o.url ?? '/cliente/agenda?visao=dia');
  const fixture = TestBed.createComponent(AgendaPage);
  fixture.detectChanges();
  await estabilizar(fixture, 2);
  const cal = o.calendario ?? calendario();
  const req = http.expectOne(BASE);
  if ('agenda' in cal) req.flush(cal);
  else req.flush(cal.corpo ?? { detail: 'Not Found' }, { status: cal.status, statusText: 'erro' });
  await estabilizar(fixture, 3);
  const t: Tela = { fixture, el: fixture.nativeElement as HTMLElement, http, confirmacao };
  if ('agenda' in cal && !o.semPeriodo) await servirPeriodo(t, o.compromissos ?? [], o.bloqueios ?? []);
  return t;
}

export function dialogo(): HTMLElement | null {
  return document.body.querySelector<HTMLElement>('dialog[open]');
}

export async function clicar(t: { fixture: ComponentFixture<unknown> }, alvo: string | Element, dentro: ParentNode = document): Promise<void> {
  const botao = (typeof alvo === 'string' ? dentro.querySelector(alvo) : alvo) as HTMLElement | null;
  expect(botao, `elemento ${String(alvo)}`).toBeTruthy();
  botao!.click();
  await estabilizar(t.fixture, 3);
}

export function digitar(alvo: Element | null, valor: string, evento = 'input'): void {
  const campo = alvo as HTMLInputElement | HTMLSelectElement | HTMLTextAreaElement;
  expect(campo, 'campo').toBeTruthy();
  campo.value = valor;
  campo.dispatchEvent(new Event(evento, { bubbles: true }));
}

// O pedido pendente (um só) do método e da rota; os que o switchMap já cancelou não contam
export function pedido(http: HttpTestingController, metodo: string, caminho: string): TestRequest {
  const todos = http.match((r) => r.method === metodo && r.url === `${BASE}${caminho}`);
  const vivos = todos.filter((r) => !r.cancelled);
  expect(vivos.length, `${metodo} ${caminho}: pedidos pendentes`).toBe(1);
  return vivos[0];
}

// Os pedidos pendentes (não cancelados) do método e da rota, tirados da fila
export function pendentes(http: HttpTestingController, metodo: string, caminho: string): TestRequest[] {
  return http.match((r) => r.method === metodo && r.url === `${BASE}${caminho}`).filter((r) => !r.cancelled);
}

// Tudo o que a pessoa lê ou ouve: texto, aria-label, title, placeholder
export function tudoQueSeLe(el: ParentNode): string {
  const partes: string[] = [el.textContent ?? ''];
  for (const n of Array.from(el.querySelectorAll('*'))) {
    for (const a of ['aria-label', 'title', 'placeholder', 'alt']) {
      const v = n.getAttribute(a);
      if (v) partes.push(v);
    }
  }
  return partes.join(' | ');
}

// Limpa as janelas que o teste deixou no body
export function limparJanelas(): void {
  document.body.querySelectorAll('app-janela-modal, app-dialogo-confirmacao').forEach((n) => n.remove());
}
