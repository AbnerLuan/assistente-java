// Spec R, CAR.18 (relatório do cliente, tela imprimível): uma folha A4 retrato com o cenário cheio (todos os blocos), logo só se tem_logo, "Deu Retorno" no rodapé, o CSS de
// impressão que tira o que não é relatório, e o item de menu. Componentes reais, API simulada, dados sintéticos.
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { estabilizar, lerArquivo, texto } from '../../test/spec40';
import { PAINEL_DE_OPERACAO, PainelDoClienteService } from '../painel-do-cliente.service';
import { RelatorioPage, fraseDoDia3 } from './relatorio.page';
import { RelatorioCompleto } from './relatorios.service';

@Component({ template: '' })
class VazioDoRelatorio {}

const MAPA = Array.from({ length: 7 }, (_, d) =>
  Array.from({ length: 24 }, (_, h) => (h === 9 + d ? d + 1 : 0)),
);

const CHEIO: RelatorioCompleto = {
  id: 7,
  tipo: 'teste_d3',
  titulo: 'Dia 3 do teste',
  desde: '2026-11-29',
  ate: '2026-12-01',
  emitido_em: '2026-12-02T07:00:00-03:00',
  versao_do_calculo: 1,
  identidade: { nome_exibicao: 'Clínica Exemplo', tem_logo: true },
  conteudo: {
    desde: '2026-11-29',
    ate: '2026-12-01',
    dias: 3,
    abertura: 'Os primeiros dias do Deu Retorno na sua clínica.',
    numeros: {
      atendidas: 12,
      fora_do_horario: 5,
      fora_do_horario_respondidas: 4,
      primeira_resposta_mediana_s: 95,
      passadas_para_a_equipe: 3,
      contatos_novos: 9,
    },
    retomadas: { enviadas: 8, responderam: 3 },
    proximos_passos: { pre_agendados: 2, marcados: 4 },
    mapa_hora: MAPA,
  },
};

let http: HttpTestingController;

async function abrir(corpo: RelatorioCompleto, id = '7', consulta = '') {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: '**', component: VazioDoRelatorio }]),
      provideHttpClient(),
      provideHttpClientTesting(),
      {
        provide: (await import('@angular/router')).ActivatedRoute,
        useValue: {
          snapshot: {
            paramMap: new Map([['id', id]]),
            queryParamMap: new Map(
              consulta
                ? [
                    ['desde', '2026-11-01'],
                    ['ate', '2026-11-30'],
                  ]
                : [],
            ),
          },
        },
      },
    ],
  });
  http = TestBed.inject(HttpTestingController);
  TestBed.inject(PainelDoClienteService).painel.set({ ...PAINEL_DE_OPERACAO, modo: 'cliente' });
  const fixture = TestBed.createComponent(RelatorioPage);
  fixture.detectChanges();
  await estabilizar(fixture, 2);
  const url = id === 'previa' ? '/api/cliente/relatorios/previa' : `/api/cliente/relatorios/${id}`;
  http.expectOne((r) => r.url === url).flush(corpo);
  await estabilizar(fixture);
  return { el: fixture.nativeElement as HTMLElement, fixture };
}

afterEach(() => localStorage.clear());

describe('Relatório imprimível (CAR.18)', () => {
  it('o cenário cheio cabe numa folha só: um único artigo com todos os blocos, sem dado de contato', async () => {
    const { el, fixture } = await abrir(CHEIO);
    expect(el.querySelectorAll('[data-folha]').length).toBe(1);
    const folha = el.querySelector('[data-folha]') as HTMLElement;
    for (const bloco of [
      'atendidas',
      'fora-do-horario',
      'primeira-resposta',
      'passadas',
      'contatos-novos',
      'retomadas',
      'proximos-passos',
    ]) {
      expect(folha.querySelector(`[data-numero="${bloco}"]`), bloco).not.toBeNull();
    }
    expect(folha.querySelectorAll('.relatorio-mapa__linha').length).toBe(7);
    expect(folha.querySelectorAll('.relatorio-mapa__celula').length).toBe(7 * 24);
    expect(texto(folha.querySelector('[data-clinica]'))).toBe('Clínica Exemplo');
    expect(texto(folha.querySelector('[data-titulo]'))).toBe('Dia 3 do teste');
    expect(texto(folha.querySelector('[data-periodo]'))).toContain('29/11/2026 a 01/12/2026');
    expect(texto(folha.querySelector('[data-frase-do-dia-3]'))).toBe(fraseDoDia3(12, 5));
    expect(texto(folha.querySelector('[data-rodape-do-relatorio]'))).toBe('Deu Retorno');
    expect(texto(folha)).not.toMatch(/\d{4,}-\d{4}|@s\.whatsapp|R\$/);
    fixture.destroy();
  });

  it('mostra o logo só se tem_logo', async () => {
    const com = await abrir(CHEIO);
    expect(com.el.querySelector('[data-logo]')).not.toBeNull();
    com.fixture.destroy();
    TestBed.resetTestingModule();
    const sem = await abrir({
      ...CHEIO,
      identidade: { nome_exibicao: 'Clínica Exemplo', tem_logo: false },
    });
    expect(sem.el.querySelector('[data-logo]')).toBeNull();
    expect(texto(sem.el.querySelector('[data-clinica]'))).toBe('Clínica Exemplo');
    sem.fixture.destroy();
  });

  it('esconde os blocos que o servidor não trouxe (retomadas e próximos passos null)', async () => {
    const { el, fixture } = await abrir({
      ...CHEIO,
      conteudo: { ...CHEIO.conteudo, retomadas: null, proximos_passos: null },
    });
    expect(el.querySelector('[data-numero="retomadas"]')).toBeNull();
    expect(el.querySelector('[data-numero="proximos-passos"]')).toBeNull();
    expect(el.querySelector('[data-numero="atendidas"]')).not.toBeNull();
    fixture.destroy();
  });

  it('a prévia ao vivo oferece guardar; o emitido não', async () => {
    const previa = await abrir(
      { ...CHEIO, id: null, tipo: 'previa', emitido_em: null },
      'previa',
      'x',
    );
    expect(previa.el.querySelector('[data-acao="guardar"]')).not.toBeNull();
    expect(texto(previa.el.querySelector('[data-periodo]'))).toContain(
      'prévia, ainda não guardada',
    );
    previa.fixture.destroy();
    TestBed.resetTestingModule();
    const emitido = await abrir(CHEIO);
    expect(emitido.el.querySelector('[data-acao="guardar"]')).toBeNull();
    expect(emitido.el.querySelector('[data-acao="imprimir"]')).not.toBeNull();
    emitido.fixture.destroy();
  });

  it('o CSS de impressão: folha A4 retrato e some o que não é relatório', async () => {
    const css = await lerArquivo('src/app/cliente/relatorios/relatorio.css');
    expect(css).toMatch(/@page\s*\{[^}]*size:\s*A4 portrait/);
    const impressao = css.slice(css.indexOf('@media print'));
    for (const seletor of [
      '.cliente-topo',
      '.cliente-lateral',
      '.cliente-barra',
      '.cliente-faixa',
      '.relatorio-acoes',
    ]) {
      expect(impressao).toContain(seletor);
    }
    expect(impressao).toMatch(/display:\s*none/);
    expect(css).toMatch(/\.relatorio-mapa\s*\{[^}]*break-inside:\s*avoid/);
  });
});
