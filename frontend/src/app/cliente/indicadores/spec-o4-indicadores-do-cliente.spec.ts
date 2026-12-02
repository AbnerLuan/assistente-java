// Spec O, O4 (CAO4.2): os indicadores do painel do cliente. Componentes reais, API simulada, dados sintéticos.
// Conferem-se: mapa por dia e hora, conversas por dia, % resolvida pela IA, motivos em linguagem do dono e a mediana da espera; nada técnico na tela (saúde, p90, falha, custo, dólar); o período
// (hoje, 7, 30, personalizado com validação) e o número; o CSV; "por atendente" só para o responsável (nem é pedido para os outros); erro com "Tentar de novo"; link no Início.
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { estabilizar, texto } from '../../test/spec40';
import { dataIso } from '../../atendimento/indicadores/indicadores.service';
import { InicioPage } from '../inicio.page';
import { PAINEL_DE_OPERACAO, PainelDoCliente, PainelDoClienteService } from '../painel-do-cliente.service';
import { IndicadoresDoClientePage } from './indicadores-do-cliente.page';
import { IndicadoresDoCliente, PorAtendente } from './indicadores-do-cliente.service';

@Component({ template: '' })
class Vazio {}

const mapa = Array.from({ length: 7 }, () => Array.from({ length: 24 }, () => 0));
mapa[2][20] = 3;
mapa[3][9] = 1;

const DADOS: IndicadoresDoCliente = {
  periodo: { desde: '2026-10-09', ate: '2026-10-15', dias: 7 },
  numero_id: null,
  numeros: [
    { numero_id: 201, apelido: 'Recepção' },
    { numero_id: 202, apelido: 'Vendas' },
  ],
  conversas_atendidas: 5,
  mapa_hora: mapa,
  por_dia: [
    { dia: '2026-10-14', conversas: 2, respondidas_ia: 2, respondidas_equipe: 0 },
    { dia: '2026-10-15', conversas: 3, respondidas_ia: 1, respondidas_equipe: 2 },
  ],
  resolvidas_pela_ia: { ligada: true, conversas: 3, resolvidas: 1, taxa: 0.3333 },
  transferencias: {
    total: 2,
    conversas: 2,
    por_motivo: [
      { motivo: 'ia', texto: 'A IA achou melhor passar para uma pessoa', total: 1 },
      { motivo: 'limite_hora', texto: 'Muitas mensagens em pouco tempo', total: 1 },
    ],
  },
  espera_apos_transferencia: { mediana_s: 1200, amostras: 2 },
};

const ATENDENTES: PorAtendente = {
  periodo: DADOS.periodo,
  numero_id: null,
  atendentes: [
    { nome: 'Ana Atendente', conversas: 2, respostas: 2, tempo_de_resposta_mediana_s: 1260 },
    { nome: 'Bruno Atendente', conversas: 1, respostas: 1, tempo_de_resposta_mediana_s: null },
  ],
};

const PAINEL: PainelDoCliente = {
  ...PAINEL_DE_OPERACAO,
  modo: 'cliente',
  cliente: { nome: 'Negócio Exemplo', nome_exibicao: null, tem_logo: false },
  responsavel: true,
  menu: ['inicio', 'conversas'],
};

let http: HttpTestingController;

function preparar(painel: PainelDoCliente = PAINEL): void {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [provideRouter([{ path: '**', component: Vazio }]), provideHttpClient(), provideHttpClientTesting()],
  });
  http = TestBed.inject(HttpTestingController);
  TestBed.inject(PainelDoClienteService).painel.set(painel);
}

async function abrir(
  dados: IndicadoresDoCliente = DADOS,
  atendentes: PorAtendente | null = ATENDENTES,
): Promise<{ el: HTMLElement; fixture: ComponentFixture<IndicadoresDoClientePage> }> {
  const fixture = TestBed.createComponent(IndicadoresDoClientePage);
  fixture.detectChanges();
  await estabilizar(fixture, 2);
  http.expectOne((r) => r.url === '/api/cliente/indicadores').flush(dados);
  if (atendentes) http.expectOne((r) => r.url === '/api/cliente/indicadores/por-atendente').flush(atendentes);
  await estabilizar(fixture);
  return { el: fixture.nativeElement as HTMLElement, fixture };
}

afterEach(() => localStorage.clear());

describe('Indicadores do cliente (CAO4.2)', () => {
  it('pede os últimos 7 dias e mostra os cartões em linguagem do dono', async () => {
    preparar();
    const { el } = await abrir();
    expect(texto(el.querySelector('[data-cartao="conversas"]'))).toContain('5');
    expect(texto(el.querySelector('[data-cartao="ia-resolveu"]'))).toContain('33%');
    expect(texto(el.querySelector('[data-cartao="ia-resolveu"]'))).toContain('1 de 3 conversas, sem passar para a equipe');
    expect(texto(el.querySelector('[data-cartao="passadas"]'))).toContain('2');
    expect(texto(el.querySelector('[data-cartao="espera"]'))).toContain('20 min');
  });

  // CAU5.11.2, CAU5.12.1 e CAU5.12.2: nomes que dizem o que medem, "N passagens em M conversas" e a coluna do dia com o nome do que conta
  it('os nomes dizem o que medem e o cartão de passadas conta passagens e conversas', async () => {
    preparar();
    const { el } = await abrir();
    expect(texto(el.querySelector('[data-cartao="espera"]'))).toContain('Espera pela equipe depois da passagem');
    expect(texto(el.querySelector('[data-cartao="passadas"] [data-passagens]'))).toBe('2 passagens em 2 conversas');
    const cabecalho = Array.from(el.querySelectorAll('[data-bloco="por-dia"] thead th')).map((th) => texto(th));
    expect(cabecalho).toContain('Respondidas pela IA');
    expect(cabecalho).toContain('Respondidas pela equipe');
    expect(texto(el.querySelector('[data-ajuda-dia]'))).toContain('Resolvidas pela IA sozinha');
  });

  it('as mensagens enviadas pelo celular aparecem como "Pelo celular (sem identificar quem respondeu)"', async () => {
    preparar();
    const semNome: PorAtendente = { ...ATENDENTES, atendentes: [{ nome: 'Sem identificação', conversas: 3, respostas: 3, tempo_de_resposta_mediana_s: 60 }] };
    const { el } = await abrir(DADOS, semNome);
    const linha = texto(el.querySelector('[data-atendente]'));
    expect(linha).toContain('Pelo celular (sem identificar quem respondeu)');
    expect(linha).not.toContain('Sem identificação');
  });

  it('mostra o mapa por dia e hora, as conversas por dia e os motivos como o dono entende', async () => {
    preparar();
    const { el } = await abrir();
    expect(el.querySelector('[data-bloco="mapa"] app-mapa-calor')).not.toBeNull();
    expect(texto(el.querySelector('[data-bloco="mapa"]'))).toContain('Quando seus clientes chamam');
    const dias = Array.from(el.querySelectorAll('[data-bloco="por-dia"] tbody tr')).map((tr) => texto(tr));
    expect(dias[0]).toContain('14/10');
    expect(dias[1]).toContain('15/10');
    const motivos = Array.from(el.querySelectorAll('[data-bloco="motivos"] tbody tr')).map((tr) => texto(tr));
    expect(motivos[0]).toContain('A IA achou melhor passar para uma pessoa');
    expect(motivos[1]).toContain('Muitas mensagens em pouco tempo');
  });

  it('nada técnico na tela: sem saúde, p90, falha, custo, dólar, colaborador nem código de motivo', async () => {
    preparar();
    const { el } = await abrir();
    const tela = texto(el).toLowerCase();
    for (const proibido of ['saúde do sistema', 'p90', 'falha', 'custo', 'dólar', 'us$', 'colaborador', 'limite_hora', 'sombra']) {
      expect(tela, proibido).not.toContain(proibido);
    }
    expect(tela).not.toMatch(/cl[ií]nica/);
  });

  it('o responsável vê o por atendente; quem não é nem pede a lista', async () => {
    preparar();
    const { el } = await abrir();
    const linhas = Array.from(el.querySelectorAll('[data-atendente]')).map((tr) => texto(tr));
    expect(linhas[0]).toContain('Ana Atendente');
    expect(linhas[0]).toContain('21 min');
    expect(linhas[1]).toContain('Bruno Atendente');
    expect(linhas[1]).toContain('—');
    TestBed.resetTestingModule();

    preparar({ ...PAINEL, responsavel: false });
    const outro = await abrir(DADOS, null);
    expect(outro.el.querySelector('[data-bloco="por-atendente"]')).toBeNull();
    http.expectNone((r) => r.url === '/api/cliente/indicadores/por-atendente');
  });

  it('o período muda o pedido: hoje, 30 dias e personalizado (com validação) e o número entra na consulta', async () => {
    preparar();
    const { el, fixture } = await abrir();
    const hoje = dataIso(new Date());
    el.querySelector<HTMLButtonElement>('[data-periodo="hoje"]')!.click();
    await estabilizar(fixture, 2);
    const pedido = http.expectOne((r) => r.url === '/api/cliente/indicadores');
    expect(pedido.request.params.get('desde')).toBe(hoje);
    expect(pedido.request.params.get('ate')).toBe(hoje);
    pedido.flush(DADOS);
    http.expectOne((r) => r.url === '/api/cliente/indicadores/por-atendente').flush(ATENDENTES);
    await estabilizar(fixture);

    el.querySelector<HTMLButtonElement>('[data-periodo="30d"]')!.click();
    await estabilizar(fixture, 2);
    const de30 = http.expectOne((r) => r.url === '/api/cliente/indicadores');
    expect(de30.request.params.get('ate')).toBe(hoje);
    de30.flush(DADOS);
    http.expectOne((r) => r.url === '/api/cliente/indicadores/por-atendente').flush(ATENDENTES);
    await estabilizar(fixture);

    const seletor = el.querySelector<HTMLSelectElement>('[data-numero]')!;
    seletor.value = '202';
    seletor.dispatchEvent(new Event('change'));
    await estabilizar(fixture, 2);
    const doNumero = http.expectOne((r) => r.url === '/api/cliente/indicadores');
    expect(doNumero.request.params.get('numero_id')).toBe('202');
    doNumero.flush({ ...DADOS, numero_id: 202 });
    http.expectOne((r) => r.url === '/api/cliente/indicadores/por-atendente').flush(ATENDENTES);
    await estabilizar(fixture);

    // personalizado: datas trocadas não saem do navegador
    el.querySelector<HTMLButtonElement>('[data-periodo="personalizado"]')!.click();
    await estabilizar(fixture, 2);
    http.match((r) => r.url.startsWith('/api/cliente/indicadores') && !r.url.endsWith('/agenda')).forEach((r) => r.flush(r.request.url.endsWith('atendente') ? ATENDENTES : DADOS));
    const desde = el.querySelector<HTMLInputElement>('[data-desde]')!;
    desde.value = '2026-10-15';
    desde.dispatchEvent(new Event('change'));
    const ate = el.querySelector<HTMLInputElement>('[data-ate]')!;
    ate.value = '2026-10-01';
    ate.dispatchEvent(new Event('change'));
    await estabilizar(fixture, 2);
    expect(texto(el.querySelector('[data-erro-periodo]'))).toContain('A data inicial precisa ser igual ou anterior à final');
    http.expectNone((r) => r.url === '/api/cliente/indicadores' && r.params.get('desde') === '2026-10-15' && r.params.get('ate') === '2026-10-01');
  });

  it('baixa o CSV do período que está na tela', async () => {
    preparar();
    const { el, fixture } = await abrir();
    const criar = vi.fn(() => 'blob:x');
    const revogar = vi.fn();
    Object.assign(URL, { createObjectURL: criar, revokeObjectURL: revogar });
    el.querySelector<HTMLButtonElement>('[data-acao="csv"]')!.click();
    const csv = http.expectOne((r) => r.url === '/api/cliente/indicadores.csv');
    expect(csv.request.params.get('desde')).toBe(dataIso(new Date(new Date().getFullYear(), new Date().getMonth(), new Date().getDate() - 6)));
    csv.flush(new Blob(['dia;numero\r\n']));
    await estabilizar(fixture);
    expect(criar).toHaveBeenCalled();
    expect(revogar).toHaveBeenCalled();
  });

  it('erro: mostra a mensagem, tira os números antigos e "Tentar de novo" pede de novo', async () => {
    preparar();
    const fixture = TestBed.createComponent(IndicadoresDoClientePage);
    fixture.detectChanges();
    await estabilizar(fixture, 2);
    http.expectOne((r) => r.url === '/api/cliente/indicadores').flush({ detail: 'x' }, { status: 500, statusText: 'Server Error' });
    http.expectOne((r) => r.url === '/api/cliente/indicadores/por-atendente').flush({ detail: 'x' }, { status: 500, statusText: 'Server Error' });
    await estabilizar(fixture);
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('[data-erro="indicadores"]')).not.toBeNull();
    el.querySelector<HTMLButtonElement>('[data-erro="indicadores"] button')!.click();
    http.expectOne((r) => r.url === '/api/cliente/indicadores').flush(DADOS);
    http.expectOne((r) => r.url === '/api/cliente/indicadores/por-atendente').flush(ATENDENTES);
    await estabilizar(fixture);
    expect(el.querySelector('[data-erro="indicadores"]')).toBeNull();
    expect(el.querySelector('[data-cartao="conversas"]')).not.toBeNull();
  });

  it('o Início leva a todos os indicadores', async () => {
    preparar();
    const fixture = TestBed.createComponent(InicioPage);
    fixture.detectChanges();
    await estabilizar(fixture, 2);
    http.match(() => true).forEach((r) => {
      if (r.request.url === '/api/cliente/inicio') {
        r.flush({
          periodo: { desde: '2026-10-09', ate: '2026-10-15' },
          atendidas: 3,
          fora_do_horario: 1,
          primeira_resposta_mediana_s: 10,
          esperando_agora: 0,
          sem_resposta_agora: 0,
          passadas_para_a_equipe: 0,
          anterior: { atendidas: 1, fora_do_horario: 0, primeira_resposta_mediana_s: 5 },
          retomadas: null,
          proximos_passos: null,
        });
      }
    });
    await estabilizar(fixture);
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('a[data-ver-indicadores]')?.getAttribute('href')).toBe('/cliente/indicadores');
  });
});
