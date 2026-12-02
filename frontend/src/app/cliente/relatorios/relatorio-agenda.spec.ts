// Spec AG8 (CAG8.4, DAG8.5): o bloco "Agenda" do relatório mensal: só quando o servidor o manda (função ligada no mês); sem ele o relatório é o de sempre. Só números.
import { Component } from '@angular/core';
import { ActivatedRoute, provideRouter } from '@angular/router';
import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { estabilizar, texto } from '../../test/spec40';
import { PAINEL_DE_OPERACAO, PainelDoClienteService } from '../painel-do-cliente.service';
import { RelatorioPage } from './relatorio.page';
import { RelatorioCompleto } from './relatorios.service';

@Component({ selector: 'app-vazio-da-agenda', template: '' })
class VazioDaAgenda {}

const SEM_AGENDA: RelatorioCompleto = {
  id: null,
  tipo: 'previa',
  titulo: 'Prévia',
  desde: '2026-12-01',
  ate: '2026-12-31',
  emitido_em: null,
  versao_do_calculo: 1,
  identidade: { nome_exibicao: 'Clínica Exemplo', tem_logo: false },
  conteudo: {
    desde: '2026-12-01',
    ate: '2026-12-31',
    dias: 31,
    abertura: null,
    numeros: { atendidas: 12, fora_do_horario: 5, fora_do_horario_respondidas: 4, primeira_resposta_mediana_s: 95, passadas_para_a_equipe: 3, contatos_novos: 9 },
    retomadas: null,
    proximos_passos: null,
    mapa_hora: Array.from({ length: 7 }, () => Array.from({ length: 24 }, () => 0)),
  },
};

const COM_AGENDA: RelatorioCompleto = {
  ...SEM_AGENDA,
  conteudo: {
    ...SEM_AGENDA.conteudo,
    agenda: {
      marcados: { ia: 6, painel: 3, grupo: 1, total: 10 },
      fora_do_horario: { total: 4, percentual: 66.7, feriado: 1, fim_de_semana: 1, noite: 2 },
      faltas: { atendidos: 8, faltas: 2, taxa: 20, sem_registro: 0 },
      recuperados_pela_espera: 3,
    },
  },
};

async function abrir(corpo: RelatorioCompleto) {
  TestBed.resetTestingModule();
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: '**', component: VazioDaAgenda }]),
      provideHttpClient(),
      provideHttpClientTesting(),
      { provide: ActivatedRoute, useValue: { snapshot: { paramMap: new Map([['id', 'previa']]), queryParamMap: new Map([['desde', '2026-12-01'], ['ate', '2026-12-31']]) } } },
    ],
  });
  const http = TestBed.inject(HttpTestingController);
  TestBed.inject(PainelDoClienteService).painel.set({ ...PAINEL_DE_OPERACAO, modo: 'cliente' } as never);
  const fixture = TestBed.createComponent(RelatorioPage);
  fixture.detectChanges();
  await estabilizar(fixture, 2);
  http.expectOne((r) => r.url === '/api/cliente/relatorios/previa').flush(corpo);
  await estabilizar(fixture);
  return fixture.nativeElement as HTMLElement;
}

afterEach(() => localStorage.clear());

describe('Bloco Agenda no relatório (CAG8.4)', () => {
  it('com o bloco do servidor mostra marcados por origem, fora do horário, faltas e recuperados', async () => {
    const el = await abrir(COM_AGENDA);
    const bloco = el.querySelector('[data-agenda-do-relatorio]')!;
    expect(bloco).not.toBeNull();
    expect(texto(bloco.querySelector('[data-numero="agenda-marcados"]'))).toContain('10');
    expect(texto(bloco.querySelector('[data-numero="agenda-marcados"]'))).toContain('6 pela IA, 3 pelo painel, 1 pelo grupo');
    expect(texto(bloco.querySelector('[data-numero="agenda-fora-do-horario"] .relatorio-numero__valor'))).toBe('4');
    expect(texto(bloco.querySelector('[data-numero="agenda-faltas"]'))).toContain('20%');
    expect(texto(bloco.querySelector('[data-numero="agenda-recuperados"] .relatorio-numero__valor'))).toBe('3');
  });

  it('sem o bloco (função desligada no mês) o relatório é o de sempre, sem nenhuma menção à agenda', async () => {
    const el = await abrir(SEM_AGENDA);
    expect(el.querySelector('[data-agenda-do-relatorio]')).toBeNull();
    expect(texto(el.querySelector('[data-numero="atendidas"]'))).toContain('12');
  });
});
