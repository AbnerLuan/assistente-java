// QA da spec 35 (painel): a Visão geral mostra o motivo do número fora do ar (mesmo texto de Números),
// só com a permissão `numeros`. API simulada; dados sintéticos.
import { ApplicationRef, Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { provideMarkdown } from 'ngx-markdown';
import { provideSpartanHlm } from '@spartan-ng/helm/utils';
import { authInterceptor } from '../../core/auth.interceptor';
import { NAVEGAR_PARA_FORA } from '../../core/auth.service';
import { Eu, Numero } from '../../core/api';
import { EuService } from '../../core/eu.service';
import { NumerosService } from '../../numeros/numeros.service';
import { IndicadoresPage } from './indicadores.page';

@Component({ template: '' })
class Vazio {}

const URL = 'atendimento/indicadores';
const BASE = '/api/atendimento/indicadores';

function numero(id: number, extra: Partial<Numero>): Numero {
  return {
    id,
    instancia: `atend-exemplo-${id}`,
    apelido: `Número ${id}`,
    telefone: null,
    status: 'desconectado',
    status_em: null,
    principal: false,
    ativo: true,
    destino_padrao: null,
    conversas: 0,
    ...extra,
  };
}

function indicadores(): Record<string, unknown> {
  const t = { mediana: null, p90: null, amostras: 0 };
  const z = {
    volume: { conversas_atendidas: 0, contatos_novos: 0, mensagens_recebidas: 0 },
    ia: { ligada: false, conversas: 0, resolvidas: 0, taxa: null },
    tempos: {
      rodadas: 0,
      respondidas_ia: 0,
      respondidas_colaborador: 0,
      sem_resposta: 0,
      primeira_resposta: t,
      primeira_resposta_ia: t,
      primeira_resposta_colaborador: t,
      espera_transferencia: t,
    },
    transferencias: { total: 0, por_motivo: [], sem_resposta: 0, com_realerta: 0 },
    fora_do_horario: { rodadas: 0, respondidas: 0 },
  };
  return {
    ...z,
    periodo: { desde: '2026-10-20', ate: '2026-10-26', dias: 7 },
    numero_id: 2,
    numeros: [{ numero_id: 2, apelido: 'ana' }],
    por_numero: [],
    por_dia: [],
    mapa_hora: [],
    saude: {
      numeros: {
        conectados: 1,
        ativos: 3,
        lista: [
          { numero_id: 2, apelido: 'ana', status: 'conectado', status_em: null },
          { numero_id: 3, apelido: 'Carla', status: 'desconectado', status_em: null },
          { numero_id: 4, apelido: 'Duda', status: 'desconectado', status_em: null },
        ],
      },
      pedidos: 0,
      falhas: { total: 0, por_codigo: {} },
      duracao_ms: { mediana: null, p90: null, amostras: 0 },
      descartadas: { total: 0, por_motivo: {} },
    },
    sombra: { avaliadas: 0, boa: 0, taxa_boa: null },
    anterior: { ...z, desde: '2026-10-13', ate: '2026-10-19' },
    sem_resposta_min: 15,
  };
}

let http: HttpTestingController;

async function abrir(eu: 'master' | Eu, lista: Numero[] | null): Promise<RouterTestingHarness> {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [
      provideRouter([
        { path: URL, component: IndicadoresPage },
        { path: '**', component: Vazio },
      ]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      provideMarkdown(),
      provideSpartanHlm(),
      { provide: NAVEGAR_PARA_FORA, useValue: () => undefined },
    ],
  });
  http = TestBed.inject(HttpTestingController);
  if (eu === 'master') TestBed.inject(EuService).definirMaster();
  else TestBed.inject(EuService).eu.set(eu);
  TestBed.inject(NumerosService).lista.set([]);
  const h = await RouterTestingHarness.create();
  await h.navigateByUrl(URL);
  const app = TestBed.inject(ApplicationRef);
  const bombear = async () => {
    for (let i = 0; i < 4; i++) {
      h.detectChanges();
      app.tick();
      await new Promise((r) => setTimeout(r, 0));
    }
  };
  await bombear();
  for (const r of http.match((x) => x.url === BASE && !x.params.has('so_saude'))) {
    if (!r.cancelled) r.flush(indicadores());
  }
  for (const r of http.match((x) => x.url.startsWith(`${BASE}/sem-resposta`))) {
    if (!r.cancelled) r.flush({ total: 0, sem_resposta_min: 15, conversas: [] });
  }
  if (lista) for (const p of http.match((x) => x.url === '/api/numeros')) p.flush(lista);
  await bombear();
  return h;
}

function celulaDe(h: RouterTestingHarness, apelido: string): string {
  const linhas = Array.from((h.routeNativeElement as HTMLElement).querySelectorAll('[data-saude-numeros] tbody tr'));
  const l = linhas.find((x) => x.querySelector('td')?.textContent?.trim() === apelido)!;
  return (l.textContent ?? '').replace(/\s+/g, ' ').trim();
}

describe('Spec 35: motivo na Visão geral', () => {
  it('CA35_9_numero_fora_do_ar_mostra_o_rotulo_do_motivo_e_conectado_nao', async () => {
    const h = await abrir('master', [
      numero(2, { status: 'conectado', motivo: 'conflito' }),
      numero(3, { motivo: 'sessao_encerrada' }),
      numero(4, { motivo: 'reconectando', proxima_tentativa: null }),
    ]);
    expect(celulaDe(h, 'Carla')).toContain('Sessão encerrada no celular: leia o QR de novo');
    expect(celulaDe(h, 'Duda')).toContain('Conexão caiu: reconectando sozinho');
    expect(celulaDe(h, 'ana')).not.toContain('Conflito');
  });

  it('CA35_9_sem_motivo_mostra_so_o_status', async () => {
    const h = await abrir('master', [numero(3, { motivo: null })]);
    // Spec 32: a coluna Modo vem depois do status ("—" quando o servidor não manda o modo)
    expect(celulaDe(h, 'Carla')).toBe('Carla Desconectado —');
  });

  it('CA35_9_sem_a_permissao_numeros_nao_consulta_a_lista_e_mostra_so_o_status', async () => {
    const semPermissao = {
      tipo: 'usuario',
      id: 7,
      login: 'sem',
      nome: 'Sem',
      trocar_senha: false,
      permissoes: { atendimento: 'ver' },
    } as unknown as Eu;
    const h = await abrir(semPermissao, null);
    http.expectNone('/api/numeros');
    expect(celulaDe(h, 'Carla')).toBe('Carla Desconectado —');
  });
});
