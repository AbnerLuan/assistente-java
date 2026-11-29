// Ajudante de teste da spec 38 para a PÁGINA do número de verdade (NumeroPage + abas por rota), com
// a API simulada. Os testes spec38-*.spec.ts importam daqui. Dados sintéticos.
import { Component, Provider } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { Routes, provideRouter, withComponentInputBinding } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { provideSpartanHlm } from '@spartan-ng/helm/utils';
import { Subject } from 'rxjs';
import { ConfigAtendimento, Eu, FuncaoPainel, Numero, ResumoDoNumero } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { EuService } from '../core/eu.service';
import { alteracoesPendentesGuard } from '../shared/alteracoes-pendentes.guard';
import { Confirmacao, PerguntaConfirmacao } from '../shared/confirmacao';
import { AbaComandos } from '../numeros/numero/aba-comandos';
import { AbaConexao } from '../numeros/numero/aba-conexao';
import { AbaContatos } from '../numeros/numero/aba-contatos';
import { AbaEquipe } from '../numeros/numero/aba-equipe';
import { AbaHorario } from '../numeros/numero/aba-horario';
import { AbaLimites } from '../numeros/numero/aba-limites';
import { AbaQuemResponde } from '../numeros/numero/aba-quem-responde';
import { AbaResumo } from '../numeros/numero/aba-resumo';
import { NumeroPage } from '../numeros/numero/numero.page';

@Component({ template: '<p data-outra-tela>outra tela</p>' })
export class OutraTela {}

// As mesmas rotas de numeros/:numeroId de app.routes.ts, com os componentes carregados direto (sem os guards
// de perfil e permissão, que os testes de permissão cobrem com as rotas reais).
export const ROTAS_NUMERO: Routes = [
  {
    path: 'numeros/:numeroId',
    component: NumeroPage,
    children: [
      { path: '', pathMatch: 'full', component: AbaResumo },
      { path: 'conexao', component: AbaConexao },
      { path: 'quem-responde', component: AbaQuemResponde, canDeactivate: [alteracoesPendentesGuard] },
      { path: 'limites', component: AbaLimites, canDeactivate: [alteracoesPendentesGuard] },
      { path: 'horario', component: AbaHorario, canDeactivate: [alteracoesPendentesGuard] },
      { path: 'equipe', component: AbaEquipe, canDeactivate: [alteracoesPendentesGuard] },
      { path: 'contatos', component: AbaContatos },
      { path: 'comandos', component: AbaComandos, canDeactivate: [alteracoesPendentesGuard] },
    ],
  },
  { path: '**', component: OutraTela },
];

export class ConfirmacaoFalsa {
  readonly perguntas: PerguntaConfirmacao[] = [];
  private readonly respostas: Subject<boolean>[] = [];
  perguntar = ((p: PerguntaConfirmacao) => {
    this.perguntas.push(p);
    const s = new Subject<boolean>();
    this.respostas.push(s);
    return s.asObservable();
  });
  // Responde a pergunta mais antiga que ainda espera
  responder(sim: boolean): void {
    const s = this.respostas.shift()!;
    s.next(sim);
    s.complete();
  }
  get pendentes(): number {
    return this.respostas.length;
  }
}

export const BASE = '/api/atendimento';

export function cfg(extra: Partial<ConfigAtendimento> = {}): ConfigAtendimento {
  return {
    numero_id: 5,
    modo: 'ia_primeiro',
    agente_id: null,
    limite_diario_usd: null,
    agrupamento_s: 8,
    carencia_s: 120,
    retorno_ia_min: 30,
    horario_json: JSON.stringify({ seg: [['08:00', '18:00']] }),
    fuso: 'America/Sao_Paulo',
    max_respostas_hora: 30,
    max_turnos_ia: 12,
    grupo_interno_jid: '120363000000000001@g.us',
    alerta_sem_resposta_min: 10,
    mensagem_transferencia: 'Vou chamar um colaborador.',
    atualizado_em: '2026-10-20T09:00:00',
    endpoint_configurado: true,
    provedor: 'empresa',
    provedor_configurado: true,
    papel: 'atendimento',
    comandos_autorizados: [],
    gateway_ativo: true,
    ...extra,
  } as ConfigAtendimento;
}

export function num(id: number, apelido: string, extra: Partial<Numero> = {}): Numero {
  return {
    id,
    instancia: `atend-${apelido.toLowerCase().replace(/\s+/g, '-')}`,
    apelido,
    telefone: null,
    status: 'conectado',
    status_em: null,
    principal: false,
    ativo: true,
    destino_padrao: null,
    conversas: 0,
    ...extra,
  };
}

export function resumo(id: number, extra: Partial<ResumoDoNumero> = {}): ResumoDoNumero {
  return {
    numero_id: id,
    modo: 'ia_primeiro',
    papel: 'atendimento',
    horario: 'dentro',
    grupo_configurado: true,
    aguardando: 0,
    sugestoes_sem_avaliacao: 0,
    ia_responde: true,
    motivo: 'ia_primeiro',
    ...extra,
  };
}

export function usuario(permissoes: Partial<Record<FuncaoPainel, 'ver' | 'editar'>>): Eu {
  return {
    tipo: 'usuario',
    id: 9,
    login: 'gestor',
    nome: 'Gestor',
    trocar_senha: false,
    permissoes,
  } as unknown as Eu;
}

export interface Ambiente {
  http: HttpTestingController;
  confirmacao: ConfirmacaoFalsa;
}

// Chamar no beforeEach (antes de qualquer TestBed.inject). `rotas` troca o quadro de rotas (os testes de
// permissão passam as rotas reais do app).
export function configurarPagina(rotas: Routes = ROTAS_NUMERO, extras: Provider[] = []): Ambiente {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  const confirmacao = new ConfirmacaoFalsa();
  TestBed.configureTestingModule({
    providers: [
      provideRouter(rotas, withComponentInputBinding()),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      provideSpartanHlm(),
      { provide: Confirmacao, useValue: confirmacao },
      ...extras,
    ],
  });
  const http = TestBed.inject(HttpTestingController);
  TestBed.inject(EuService).definirMaster();
  return { http, confirmacao };
}

export async function bombear(h: { detectChanges(): void }, vezes = 3): Promise<void> {
  for (let i = 0; i < vezes; i++) {
    h.detectChanges();
    await new Promise((r) => setTimeout(r, 0));
  }
  h.detectChanges();
}

export const raiz = (h: RouterTestingHarness): HTMLElement => h.routeNativeElement as HTMLElement;
export const q = <T extends HTMLElement = HTMLElement>(h: RouterTestingHarness, s: string): T | null =>
  raiz(h).querySelector<T>(s);
export const qa = <T extends HTMLElement = HTMLElement>(h: RouterTestingHarness, s: string): T[] =>
  Array.from(raiz(h).querySelectorAll<T>(s));
export const texto = (e: Element | null | undefined): string => (e?.textContent ?? '').replace(/\s+/g, ' ').trim();

export interface Dados {
  // Configuração de cada número (por id); o que faltar vira cfg({ numero_id })
  configs?: Record<number, ConfigAtendimento>;
  numeros?: Numero[];
  resumos?: ResumoDoNumero[];
  // Conversas silenciadas e bloqueios por número
  silenciadas?: Record<number, unknown[]>;
  bloqueios?: Record<number, unknown[]>;
  // Números que a IA não responde ("Não é cliente") por número
  ignorados?: Record<number, unknown[]>;
  grupos?: unknown[];
}

// Responde o que a página e a aba pedem (lista de números, config, resumo, bloqueios, silenciadas, grupos).
// Devolve o que sobrou sem resposta.
export function responderTudo(http: HttpTestingController, d: Dados = {}): void {
  const numeros = d.numeros ?? [num(5, 'Loja Centro'), num(6, 'Loja Norte')];
  for (let volta = 0; volta < 3; volta++) {
    http.match((r) => r.method === 'GET' && r.url === '/api/numeros').forEach((r) => r.flush(numeros));
    http
      .match((r) => r.method === 'GET' && /\/numeros\/\d+\/config$/.test(r.url))
      .forEach((r) => {
        const id = Number(/numeros\/(\d+)\/config/.exec(r.request.url)![1]);
        r.flush(d.configs?.[id] ?? cfg({ numero_id: id }));
      });
    http
      .match((r) => r.method === 'GET' && r.url === `${BASE}/numeros/resumo`)
      .forEach((r) => r.flush(d.resumos ?? numeros.map((n) => resumo(n.id))));
    http
      .match((r) => r.method === 'GET' && /\/numeros\/\d+\/bloqueios$/.test(r.url))
      .forEach((r) => {
        const id = Number(/numeros\/(\d+)\/bloqueios/.exec(r.request.url)![1]);
        r.flush(d.bloqueios?.[id] ?? []);
      });
    http
      .match((r) => r.method === 'GET' && /\/numeros\/\d+\/ignorados$/.test(r.url))
      .forEach((r) => {
        const id = Number(/numeros\/(\d+)\/ignorados/.exec(r.request.url)![1]);
        r.flush(d.ignorados?.[id] ?? []);
      });
    http
      .match((r) => r.method === 'GET' && r.url === `${BASE}/conversas`)
      .forEach((r) => {
        const id = Number(r.request.params.get('numero_id'));
        r.flush(d.silenciadas?.[id] ?? []);
      });
    http
      .match((r) => r.method === 'GET' && /\/numeros\/\d+\/grupos$/.test(r.url))
      .forEach((r) => r.flush(d.grupos ?? []));
  }
}

// Abre a URL pela rota, e responde a carga. O harness devolvido tem o NumeroPage dentro.
export async function abrirPagina(http: HttpTestingController, url: string, d: Dados = {}): Promise<RouterTestingHarness> {
  const h = await RouterTestingHarness.create();
  await h.navigateByUrl(url);
  await bombear(h);
  responderTudo(http, d);
  await bombear(h);
  responderTudo(http, d);
  await bombear(h);
  return h;
}

export function so(http: HttpTestingController, metodo: string, fim: string): TestRequest[] {
  return http.match((r) => r.method === metodo && r.url.endsWith(fim));
}

