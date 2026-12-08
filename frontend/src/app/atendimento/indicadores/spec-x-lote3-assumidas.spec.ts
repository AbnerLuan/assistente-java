// Spec X, lote 3 (CAX12.3): a Visão geral mostra sempre a linha "A equipe assumiu sem a IA passar: N", inclusive com N = 0. API simulada; dados sintéticos.
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { provideMarkdown } from 'ngx-markdown';
import { provideSpartanHlm } from '@spartan-ng/helm/utils';
import { authInterceptor } from '../../core/auth.interceptor';
import { NAVEGAR_PARA_FORA } from '../../core/auth.service';
import { EuService } from '../../core/eu.service';
import { NumerosService } from '../../numeros/numeros.service';
import { texto } from '../../test/spec40';
import { IndicadoresPage } from './indicadores.page';

@Component({ template: '' })
class Vazio {}

const BASE = '/api/atendimento/indicadores';

function corpo(assumidas: { total: number; conversas: number } | undefined): Record<string, unknown> {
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
    transferencias: { total: 0, por_motivo: [], sem_resposta: 0, com_realerta: 0, ...(assumidas ? { assumidas_pela_equipe: assumidas } : {}) },
    fora_do_horario: { rodadas: 0, respondidas: 0 },
  };
  return {
    ...z,
    periodo: { desde: '2026-10-20', ate: '2026-10-26', dias: 7 },
    numero_id: null,
    numeros: [{ numero_id: 2, apelido: 'ana' }],
    por_numero: [],
    por_dia: [],
    mapa_hora: [],
    saude: {
      numeros: { conectados: 0, ativos: 0, lista: [] },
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

async function abrir(assumidas: { total: number; conversas: number } | undefined): Promise<HTMLElement> {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [
      provideRouter([
        { path: 'atendimento/indicadores', component: IndicadoresPage },
        { path: '**', component: Vazio },
      ]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      provideMarkdown(),
      provideSpartanHlm(),
      { provide: NAVEGAR_PARA_FORA, useValue: () => undefined },
    ],
  });
  const http = TestBed.inject(HttpTestingController);
  TestBed.inject(EuService).definirMaster();
  TestBed.inject(NumerosService).lista.set([]);
  const h = await RouterTestingHarness.create();
  await h.navigateByUrl('atendimento/indicadores');
  for (let i = 0; i < 4; i++) {
    h.detectChanges();
    await new Promise((r) => setTimeout(r, 0));
  }
  for (const r of http.match((x) => x.url === BASE && !x.params.has('so_saude'))) if (!r.cancelled) r.flush(corpo(assumidas));
  for (const r of http.match((x) => x.url.startsWith(`${BASE}/sem-resposta`))) if (!r.cancelled) r.flush({ total: 0, sem_resposta_min: 15, conversas: [] });
  for (const r of http.match((x) => x.url === '/api/numeros')) r.flush([]);
  for (let i = 0; i < 4; i++) {
    h.detectChanges();
    await new Promise((r) => setTimeout(r, 0));
  }
  return h.routeNativeElement as HTMLElement;
}

afterEach(() => localStorage.clear());

describe('CAX12.3: a linha das conversas assumidas pela equipe', () => {
  it('com 23 assumidas: "A equipe assumiu sem a IA passar: 23"', async () => {
    const el = await abrir({ total: 23, conversas: 23 });
    expect(texto(el.querySelector('[data-assumidas]'))).toBe('A equipe assumiu sem a IA passar: 23');
  });

  it('com 0 (ou sem o bloco): a linha segue lá, com 0', async () => {
    const el = await abrir({ total: 0, conversas: 0 });
    expect(texto(el.querySelector('[data-assumidas]'))).toBe('A equipe assumiu sem a IA passar: 0');
    TestBed.resetTestingModule();
    const sem = await abrir(undefined);
    expect(texto(sem.querySelector('[data-assumidas]'))).toBe('A equipe assumiu sem a IA passar: 0');
  });
});
