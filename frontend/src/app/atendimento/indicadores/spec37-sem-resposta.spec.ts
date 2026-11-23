// Spec 37, CA37.11: na Visão geral, "Sem resposta agora" vem logo abaixo dos números de destaque e antes dos
// gráficos (série, transferências, mapa de calor, tabela por colaborador e saúde). API simulada
// (HttpTestingController); dados sintéticos (as fábricas repetem as da spec 14).
import { ApplicationRef, Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { HttpRequest, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { provideMarkdown } from 'ngx-markdown';
import { provideSpartanHlm } from '@spartan-ng/helm/utils';
import { authInterceptor } from '../../core/auth.interceptor';
import { NAVEGAR_PARA_FORA } from '../../core/auth.service';
import { ConversaSemResposta, Indicadores, IndicadoresPorDia, SemRespostaAgora, TemposIndicador } from '../../core/api';
import { IndicadoresPage } from './indicadores.page';
import { dataIso } from './indicadores.service';

@Component({ template: 'outra' })
class Vazio {}

// eslint-disable-next-line @typescript-eslint/no-explicit-any
type Qualquer = any;

const BASE = '/api/atendimento/indicadores';
const SR = `${BASE}/sem-resposta`;
const URL_PERSONALIZADO = '/atendimento/indicadores?periodo=personalizado&desde=2026-10-11&ate=2026-10-17';

function t(mediana: number | null, p90: number | null = mediana, amostras = mediana === null ? 0 : 3): TemposIndicador {
  return { mediana_s: mediana, p90_s: p90, amostras };
}

function totais(conversas: number, taxa: number | null, mediana: number | null, espera: number | null) {
  return {
    volume: { conversas_atendidas: conversas, contatos_novos: 2, mensagens_recebidas: conversas * 3 },
    ia: { ligada: true, conversas, resolvidas: 1, taxa },
    tempos: {
      rodadas: conversas + 1,
      respondidas_ia: 3,
      respondidas_colaborador: 1,
      sem_resposta: 1,
      primeira_resposta: t(mediana),
      primeira_resposta_ia: t(mediana),
      primeira_resposta_colaborador: t(mediana),
      espera_transferencia: t(espera),
    },
    transferencias: {
      total: 3,
      por_motivo: [
        { motivo: 'ia', rotulo: 'pedida pela empresa', total: 2 },
        { motivo: 'erro_ia', rotulo: 'falhas seguidas do sistema da empresa', total: 1 },
      ],
      sem_resposta: 1,
      com_realerta: 2,
    },
    fora_do_horario: { rodadas: 1, respondidas: 0 },
  };
}

function dias(n: number, inicio = '2026-10-11'): IndicadoresPorDia[] {
  const base = new Date(`${inicio}T12:00:00`);
  return Array.from({ length: n }, (_, i) => {
    const d = new Date(base);
    d.setDate(d.getDate() + i);
    return { dia: dataIso(d), conversas: i === n - 1 ? 4 : i % 3, respondidas_ia: i === n - 1 ? 3 : 0, respondidas_colaborador: i === n - 1 ? 1 : 0 };
  });
}

function mapa(): number[][] {
  const m = Array.from({ length: 7 }, () => Array.from({ length: 24 }, () => 0));
  m[1][14] = 23;
  m[0][9] = 1;
  return m;
}

function indicadores(extra: Partial<Indicadores> = {}): Indicadores {
  return {
    ...totais(4, 0.25, 90, 600),
    periodo: { desde: '2026-10-11', ate: '2026-10-17', dias: 7 },
    numero_id: null,
    numeros: [
      { numero_id: 1, apelido: 'Bruno' },
      { numero_id: 2, apelido: 'ana' },
    ],
    por_numero: [
      { numero_id: 1, apelido: 'Bruno', conversas: 3, respondidas_ia: 2, transferencias_recebidas: 1, primeira_resposta_colaborador: t(60, 120), espera_transferencia: t(300), sem_resposta: 0 },
      { numero_id: 2, apelido: 'ana', conversas: 10, respondidas_ia: 7, transferencias_recebidas: 2, primeira_resposta_colaborador: t(30, 45), espera_transferencia: t(null), sem_resposta: 1 },
    ],
    por_dia: dias(7),
    mapa_hora: mapa(),
    saude: {
      numeros: {
        conectados: 1,
        ativos: 2,
        lista: [
          { numero_id: 1, apelido: 'Bruno', status: 'conectado', status_em: '2026-10-17T10:00:00' },
          { numero_id: 2, apelido: 'ana', status: 'desconectado', status_em: null },
        ],
      },
      pedidos: 40,
      falhas: { total: 2, por_codigo: { timeout: 2 } },
      duracao_ms: { mediana: 1200, p90: 4000, amostras: 40 },
      descartadas: { total: 1, por_motivo: { cliente_escreveu: 1 } },
    },
    sombra: { avaliadas: 10, boa: 8, taxa_boa: 0.8 },
    anterior: { ...totais(2, 0.2, 90, 600), desde: '2026-10-04', ate: '2026-10-10' },
    sem_resposta_min: 15,
    ...extra,
  } as Indicadores;
}

function conversa(id: number): ConversaSemResposta {
  return {
    conversa_id: id,
    numero_id: 1,
    numero_apelido: 'Bruno',
    nome: `Cliente ${id}`,
    estado: 'ia',
    desde: '2026-10-17T09:00:00',
    ultima_em: '2026-10-17T09:05:00',
    ultima_mensagem: 'quero saber do pedido',
  };
}

function semResposta(total = 12, n = 2): SemRespostaAgora {
  return { total, sem_resposta_min: 15, conversas: Array.from({ length: n }, (_, i) => conversa(10 + i)) };
}

let http: HttpTestingController;

beforeEach(() => {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [
      provideRouter([
        { path: 'atendimento/indicadores', component: IndicadoresPage },
        { path: 'atendimento/:id', component: Vazio },
        { path: 'login', component: Vazio },
      ]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      provideMarkdown(),
      provideSpartanHlm(),
      { provide: NAVEGAR_PARA_FORA, useValue: () => undefined },
    ],
  });
  http = TestBed.inject(HttpTestingController);
});

afterEach(() => localStorage.clear());

async function bombear(h: RouterTestingHarness, voltas = 4): Promise<void> {
  const app = TestBed.inject(ApplicationRef);
  for (let i = 0; i < voltas; i++) {
    h.detectChanges();
    app.tick();
    await new Promise((r) => setTimeout(r, 0));
  }
  h.detectChanges();
}

const eh = (url: string, saude: boolean) => (r: HttpRequest<unknown>) => r.url === url && r.params.has('so_saude') === saude;
const pendentes = (url: string, saude: boolean): TestRequest[] => http.match(eh(url, saude)).filter((r) => !r.cancelled);

async function abrir(dados: Indicadores = indicadores(), sr: SemRespostaAgora = semResposta()): Promise<HTMLElement> {
  const h = await RouterTestingHarness.create();
  await h.navigateByUrl(URL_PERSONALIZADO);
  await bombear(h);
  for (const r of pendentes(BASE, false)) r.flush(dados as Qualquer);
  for (const r of http.match((x) => x.url === SR).filter((x) => !x.cancelled)) r.flush(sr as Qualquer);
  await bombear(h);
  return h.routeNativeElement as HTMLElement;
}

function antes(a: Element, b: Element): boolean {
  return !!(a.compareDocumentPosition(b) & Node.DOCUMENT_POSITION_FOLLOWING);
}

describe('CA37.11 Visão geral: "Sem resposta agora" sobe', () => {
  it('CA37.11 vem depois dos números de destaque e antes dos gráficos', async () => {
    const raiz = await abrir();
    const destaques = raiz.querySelector('section[aria-label="Números de destaque"]')!;
    const sem = raiz.querySelector('#sem-resposta-agora')!;
    expect(destaques).not.toBeNull();
    expect(sem).not.toBeNull();
    expect(antes(destaques, sem)).toBe(true);
    for (const id of ['titulo-serie', 'titulo-transferencias', 'titulo-mapa', 'titulo-colaborador', 'titulo-saude']) {
      const secao = raiz.querySelector(`section[aria-labelledby="${id}"]`);
      expect(secao, id).not.toBeNull();
      expect(antes(sem, secao!), id).toBe(true);
    }
  });

  it('CA37.11 é a primeira seção depois dos números de destaque (logo abaixo)', async () => {
    const raiz = await abrir();
    const destaques = raiz.querySelector('section[aria-label="Números de destaque"]')!;
    expect(destaques.nextElementSibling?.id).toBe('sem-resposta-agora');
  });

  it('CA37.11 sem ninguém sem resposta (lista vazia) a seção continua no mesmo lugar', async () => {
    const raiz = await abrir(indicadores(), semResposta(0, 0));
    const destaques = raiz.querySelector('section[aria-label="Números de destaque"]')!;
    expect(destaques.nextElementSibling?.id).toBe('sem-resposta-agora');
  });

  it('CA37.11 o link do cartão "Sem resposta" ainda leva a essa seção (o id continua)', async () => {
    const raiz = await abrir();
    expect(raiz.querySelectorAll('#sem-resposta-agora')).toHaveLength(1);
    expect(raiz.querySelector('[data-destaque="sem-resposta"] button')).not.toBeNull();
  });
});
