// Spec R, R3 (CAR.14 e CAR.15 na tela): a conta em reais no dia 20 e na prévia, o convite sem valor médio, e o campo em reais convertido para centavos sem ponto flutuante.
// Componente real, API simulada, dados sintéticos.
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { estabilizar, texto } from '../../test/spec40';
import { PAINEL_DE_OPERACAO, PainelDoClienteService } from '../painel-do-cliente.service';
import { RelatorioPage } from './relatorio.page';
import { centavosParaCampo, formatarReais, reaisParaCentavos } from './reais';
import { RelatorioCompleto } from './relatorios.service';

@Component({ selector: 'app-vazio-da-conta', template: '' })
class VazioDaConta {}

const BASE: RelatorioCompleto = {
  id: null,
  tipo: 'previa',
  titulo: 'Prévia',
  desde: '2026-09-20',
  ate: '2026-10-09',
  emitido_em: null,
  versao_do_calculo: 1,
  identidade: { nome_exibicao: 'Clínica Exemplo', tem_logo: false },
  conteudo: {
    desde: '2026-09-20',
    ate: '2026-10-09',
    dias: 20,
    abertura: null,
    numeros: {
      atendidas: 12,
      fora_do_horario: 5,
      fora_do_horario_respondidas: 4,
      primeira_resposta_mediana_s: 95,
      passadas_para_a_equipe: 3,
      contatos_novos: 9,
    },
    retomadas: null,
    proximos_passos: { pre_agendados: 3, marcados: 4 },
    mapa_hora: Array.from({ length: 7 }, () => Array.from({ length: 24 }, () => 0)),
  },
};

const COM_CONTA: RelatorioCompleto = {
  ...BASE,
  conteudo: {
    ...BASE.conteudo,
    conta_em_reais: {
      avaliacoes: 7,
      valor_medio_centavos: 35000,
      total_centavos: 245000,
      fora_do_horario: 4,
    },
  },
};

const SEM_VALOR: RelatorioCompleto = {
  ...BASE,
  conteudo: { ...BASE.conteudo, conta_em_reais_motivo: 'sem_valor_medio' },
};

let http: HttpTestingController;

async function abrirPrevia(corpo: RelatorioCompleto, modo: 'editar' | 'ver' = 'editar') {
  TestBed.resetTestingModule();
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: '**', component: VazioDaConta }]),
      provideHttpClient(),
      provideHttpClientTesting(),
      {
        provide: (await import('@angular/router')).ActivatedRoute,
        useValue: {
          snapshot: {
            paramMap: new Map([['id', 'previa']]),
            queryParamMap: new Map([
              ['desde', '2026-09-20'],
              ['ate', '2026-10-09'],
            ]),
          },
        },
      },
    ],
  });
  http = TestBed.inject(HttpTestingController);
  TestBed.inject(PainelDoClienteService).painel.set({
    ...PAINEL_DE_OPERACAO,
    modo: 'cliente',
    ver_como: modo === 'ver' ? { modo: 'ver' } : undefined,
  } as never);
  const fixture = TestBed.createComponent(RelatorioPage);
  fixture.detectChanges();
  await estabilizar(fixture, 2);
  http.expectOne((r) => r.url === '/api/cliente/relatorios/previa').flush(corpo);
  await estabilizar(fixture);
  return { el: fixture.nativeElement as HTMLElement, fixture };
}

afterEach(() => localStorage.clear());

describe('Conversão de reais para centavos (R3)', () => {
  it('converte só com inteiros, sem erro de arredondamento', () => {
    expect(reaisParaCentavos('350')).toBe(35000);
    expect(reaisParaCentavos('350,00')).toBe(35000);
    expect(reaisParaCentavos('R$ 350,50')).toBe(35050);
    expect(reaisParaCentavos('1.234,5')).toBe(123450);
    expect(reaisParaCentavos('0,29')).toBe(29);
    expect(reaisParaCentavos('19,99')).toBe(1999);
    expect(reaisParaCentavos('100.000,00')).toBe(10_000_000);
  });

  it('recusa vazio, zero, letra, ponto decimal, negativo e acima do teto', () => {
    for (const ruim of ['', '0', '0,00', 'abc', '350.5', '-10', '1,234', '100.000,01', '3 50']) {
      expect(reaisParaCentavos(ruim), ruim).toBeNull();
    }
  });

  it('formata centavos inteiros em reais do Brasil', () => {
    expect(formatarReais(245000)).toBe('R$ 2.450,00');
    expect(formatarReais(29)).toBe('R$ 0,29');
    expect(centavosParaCampo(123450)).toBe('1.234,50');
  });
});

describe('Conta em reais no relatório (CAR.14 e CAR.15)', () => {
  it('mostra o total, a fórmula e o fora do horário, com a ressalva de estimativa', async () => {
    const { el } = await abrirPrevia(COM_CONTA);
    expect(texto(el.querySelector('[data-conta-total]'))).toBe(
      'R$ 2.450,00 em avaliações marcadas pela IA',
    );
    expect(texto(el.querySelector('[data-conta-detalhe]'))).toContain(
      '7 avaliações × R$ 350,00: estimativa com o valor que você informou',
    );
    expect(texto(el.querySelector('[data-conta-fora-do-horario]'))).toContain(
      '4 conversas que antes esperavam até o dia seguinte',
    );
    expect(el.querySelector('[data-conta-convite]')).toBeNull();
  });

  it('sem valor médio mostra o convite e o campo, e nada inventado', async () => {
    const { el } = await abrirPrevia(SEM_VALOR);
    expect(texto(el.querySelector('[data-conta-convite]'))).toContain(
      'Informe o valor médio de uma avaliação para ver a conta',
    );
    expect(el.querySelector('[data-conta-total]')).toBeNull();
    expect(el.querySelector('[data-campo-valor-medio]')).not.toBeNull();
  });

  it('sem o motivo e sem a conta (outros tipos, chave desligada, sem a V) o bloco some', async () => {
    const { el } = await abrirPrevia(BASE);
    expect(el.querySelector('[data-conta-em-reais]')).toBeNull();
    expect(el.querySelector('[data-conta-convite]')).toBeNull();
    expect(el.querySelector('[data-valor-medio]')).toBeNull();
    const { el: semV } = await abrirPrevia({
      ...BASE,
      conteudo: {
        ...BASE.conteudo,
        proximos_passos: null,
        conta_em_reais_motivo: 'sem_proximo_passo',
      },
    });
    expect(semV.querySelector('[data-conta-convite]')).toBeNull();
  });

  it('guarda o valor em centavos inteiros e recarrega a prévia com a conta', async () => {
    const { el, fixture } = await abrirPrevia(SEM_VALOR);
    const campo = el.querySelector('[data-campo-valor-medio]') as HTMLInputElement;
    campo.value = '350,00';
    campo.dispatchEvent(new Event('input'));
    (el.querySelector('[data-valor-medio]') as HTMLFormElement).dispatchEvent(new Event('submit'));
    const put = http.expectOne((r) => r.url === '/api/cliente/relatorios/config');
    expect(put.request.method).toBe('PUT');
    expect(put.request.body).toEqual({ valor_medio_centavos: 35000 });
    put.flush({ valor_medio_centavos: 35000 });
    await estabilizar(fixture, 2);
    http.expectOne((r) => r.url === '/api/cliente/relatorios/previa').flush(COM_CONTA);
    await estabilizar(fixture);
    expect(texto(el.querySelector('[data-conta-total]'))).toContain('R$ 2.450,00');
  });

  it('valor inválido não chama a API e mostra o erro no campo', async () => {
    const { el, fixture } = await abrirPrevia(SEM_VALOR);
    const campo = el.querySelector('[data-campo-valor-medio]') as HTMLInputElement;
    campo.value = '350.5';
    campo.dispatchEvent(new Event('input'));
    (el.querySelector('[data-valor-medio]') as HTMLFormElement).dispatchEvent(new Event('submit'));
    await estabilizar(fixture);
    http.expectNone((r) => r.url === '/api/cliente/relatorios/config');
    expect(texto(el.querySelector('[data-erro="valor-medio"]'))).toContain('Informe um valor');
  });

  it('a equipe em "ver como" só lê: o campo não aparece', async () => {
    const { el } = await abrirPrevia(SEM_VALOR, 'ver');
    expect(el.querySelector('[data-valor-medio]')).toBeNull();
    expect(el.querySelector('[data-conta-convite]')).not.toBeNull();
  });
});
