// Ajudantes dos testes da spec AG2 (configurar a agenda). Sem describe/it: os spec-ag2-*.spec.ts importam daqui.
// API sempre simulada (HttpTestingController); dados sintéticos.
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { Observable, of } from 'rxjs';
import { Eu } from '../core/api';
import { EuService } from '../core/eu.service';
import { Confirmacao, PerguntaConfirmacao } from '../shared/confirmacao';
import { ConfiguracaoDaAgendaOut, RecursoDaAgenda, ServicoDaAgenda } from '../cliente/agenda/agenda.tipos';
import { ConfigurarAgendaPage } from '../cliente/agenda/configurar-agenda.page';
import { PAINEL_DE_OPERACAO, PainelDoCliente, PainelDoClienteService } from '../cliente/painel-do-cliente.service';
import { estabilizar, usuario } from './spec40';

export { estabilizar, texto } from './spec40';

@Component({ selector: 'app-vazio-ag2', template: '' })
class Vazio {}

export const URL_CONFIG = '/api/cliente/agenda/configuracao';

export const EXPEDIENTE = {
  seg: [['08:00', '18:00']],
  ter: [['08:00', '18:00']],
  qua: [['08:00', '18:00']],
  qui: [['08:00', '18:00']],
  sex: [['08:00', '18:00']],
  sab: [],
  dom: [],
};

export function recurso(parte: Partial<RecursoDaAgenda> = {}): RecursoDaAgenda {
  return { id: 1, tipo: 'profissional', nome: 'Negócio Exemplo', expediente: null, ordem: 0, ativo: true, compromissos_futuros: 0, ...parte };
}

export function servico(parte: Partial<ServicoDaAgenda> = {}): ServicoDaAgenda {
  return {
    id: 10,
    nome: 'Limpeza de pele',
    duracao_min: 60,
    pausa_inicio_min: null,
    pausa_min: null,
    intervalo_depois_min: 0,
    ia_pode_marcar: true,
    nota_para_ia: null,
    ativo: true,
    recurso_ids: [],
    compromissos_futuros: 0,
    ...parte,
  };
}

// A agenda padrão de um cliente que nunca ligou a agenda (assistente): um profissional, nenhum serviço, o horário do número
export function configuracao(parte: Partial<ConfiguracaoDaAgendaOut> = {}, agenda: Partial<ConfiguracaoDaAgendaOut['agenda']> = {}): ConfiguracaoDaAgendaOut {
  return {
    agenda: {
      nome: 'Agenda',
      fuso: 'America/Sao_Paulo',
      expediente: EXPEDIENTE as never,
      ativa: false,
      ligada_em: null,
      modo_ia: 'marca',
      antecedencia_min: 120,
      horizonte_dias: 30,
      passo_min: 30,
      ofertas: 3,
      max_futuros_por_contato: 3,
      ia_altera_ate_horas: 2,
      distribuicao: 'equilibrio',
      sugerir_apos_faltas: 2,
      pendente_validade_min: 720,
      confirmacao_ativa: true,
      confirmacao_hora: '17:00',
      lembrete_min_antes: null,
      lista_de_espera: true,
      texto_confirmacao: null,
      texto_lembrete: null,
      ...agenda,
    },
    recursos: [recurso()],
    servicos: [],
    ...parte,
  };
}

// Uma agenda que já foi ligada uma vez (abas), com dois serviços
export function configuracaoLigada(parte: Partial<ConfiguracaoDaAgendaOut> = {}, agenda: Partial<ConfiguracaoDaAgendaOut['agenda']> = {}): ConfiguracaoDaAgendaOut {
  return configuracao(
    { servicos: [servico(), servico({ id: 11, nome: 'Design de sobrancelha', duracao_min: 30 })], ...parte },
    { ativa: true, ligada_em: '2026-12-01T10:00:00-03:00', ...agenda },
  );
}

export const PAINEL: PainelDoCliente = {
  ...PAINEL_DE_OPERACAO,
  modo: 'cliente',
  cliente: { nome: 'Negócio Exemplo', nome_exibicao: null, tem_logo: false },
  responsavel: true,
  menu: ['inicio', 'conversas', 'configurar', 'agenda-configurar', 'whatsapp', 'conta'],
};

export interface Preparo {
  eu?: Eu | null;
  painel?: PainelDoCliente;
  // Abre já neste passo (?etapa=)
  etapa?: string;
}

// O Confirmacao de mentira: guarda as perguntas e responde o que o teste mandar
export class ConfirmacaoFalsa {
  readonly perguntas: PerguntaConfirmacao[] = [];
  resposta = true;
  perguntar(p: PerguntaConfirmacao): Observable<boolean> {
    this.perguntas.push(p);
    return of(this.resposta);
  }
}

export interface Tela {
  fixture: ComponentFixture<ConfigurarAgendaPage>;
  el: HTMLElement;
  http: HttpTestingController;
  confirmacao: ConfirmacaoFalsa;
}

export function preparar(opcoes: Preparo = {}): { http: HttpTestingController; confirmacao: ConfirmacaoFalsa } {
  // Mais de uma tela no mesmo teste: cada uma parte de um módulo novo
  TestBed.resetTestingModule();
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  const confirmacao = new ConfirmacaoFalsa();
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: '**', component: Vazio }]),
      provideHttpClient(),
      provideHttpClientTesting(),
      { provide: Confirmacao, useValue: confirmacao },
    ],
  });
  TestBed.inject(PainelDoClienteService).painel.set(opcoes.painel ?? PAINEL);
  if (opcoes.eu !== null) TestBed.inject(EuService).eu.set(opcoes.eu ?? usuario({ cliente_config: 'editar' } as Eu['permissoes'], 'ATENDIMENTO'));
  return { http: TestBed.inject(HttpTestingController), confirmacao };
}

// Abre a tela e responde ao GET da configuração (ou ao erro dado)
export async function abrir(config: ConfiguracaoDaAgendaOut | { status: number; corpo?: unknown } | null, opcoes: Preparo = {}): Promise<Tela> {
  const { http, confirmacao } = preparar(opcoes);
  if (opcoes.etapa) await TestBed.inject(Router).navigateByUrl(`/cliente/agenda/configurar?etapa=${opcoes.etapa}`);
  const fixture = TestBed.createComponent(ConfigurarAgendaPage);
  fixture.detectChanges();
  await estabilizar(fixture, 2);
  if (config) {
    const req = http.expectOne(URL_CONFIG);
    if ('agenda' in config) req.flush(config);
    else req.flush(config.corpo ?? { detail: 'Not Found' }, { status: config.status, statusText: 'erro' });
    await estabilizar(fixture, 3);
  }
  return { fixture, el: fixture.nativeElement as HTMLElement, http, confirmacao };
}

// A próxima chamada à API (as da tela saem em sequência: uma por item)
export async function proxima(t: Tela, metodo: string, url: string): Promise<TestRequest> {
  await estabilizar(t.fixture, 3);
  return t.http.expectOne((r) => r.method === metodo && r.url === url);
}

export async function responder(t: Tela, metodo: string, url: string, corpo: object, status = 200): Promise<TestRequest> {
  const req = await proxima(t, metodo, url);
  if (status >= 400) req.flush(corpo, { status, statusText: 'erro' });
  else req.flush(corpo);
  await estabilizar(t.fixture, 3);
  return req;
}

export function digitar(t: Tela, alvo: string | Element, valor: string, evento = 'input'): void {
  const campo = (typeof alvo === 'string' ? t.el.querySelector(alvo) : alvo) as HTMLInputElement | HTMLSelectElement | HTMLTextAreaElement;
  campo.value = valor;
  campo.dispatchEvent(new Event(evento, { bubbles: true }));
}

export async function clicar(t: Tela, alvo: string | Element): Promise<void> {
  const botao = (typeof alvo === 'string' ? t.el.querySelector(alvo) : alvo) as HTMLElement;
  expect(botao, `elemento ${String(alvo)}`).toBeTruthy();
  botao.click();
  await estabilizar(t.fixture, 3);
}

export async function enviar(t: Tela): Promise<void> {
  t.el.querySelector('form')!.dispatchEvent(new Event('submit', { cancelable: true }));
  await estabilizar(t.fixture, 3);
}

export function passoAtual(t: Tela): string | null {
  return t.el.querySelector('[data-passo]')?.getAttribute('data-passo') ?? null;
}

// Tudo o que a pessoa lê ou ouve numa tela: texto, aria-label, title, placeholder, alt
export function tudoQueSeLe(el: HTMLElement): string {
  const partes: string[] = [el.textContent ?? ''];
  for (const n of Array.from(el.querySelectorAll('*'))) {
    for (const a of ['aria-label', 'title', 'placeholder', 'alt', 'aria-description']) {
      const v = n.getAttribute(a);
      if (v) partes.push(v);
    }
  }
  return partes.join(' | ');
}
