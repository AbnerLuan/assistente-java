// QA do lote 3 (spec X, X10 a X13): ataques no front. Limites do relógio no término do acompanhado (exatamente no término, 1 s antes, fuso de Brasília x UTC x Tóquio, meia-noite),
// fuso inválido, textos da retomada nas bordas, a aba Retomada em cada estado (sem campo nem botão), o Salvar do Configurar (voltar ao original, depois de salvar, "Ver como" em
// cada etapa) e nenhuma palavra proibida em cada motivo mesmo sem a frase do servidor. Componentes reais, API simulada, dado sintético.
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { MotivoIa, Numero } from '../core/api';
import { estabilizar, texto } from '../test/spec40';
import { ConfigurarPage } from './configurar.page';
import { AtendimentoDoCliente, RetomadaDoCliente } from './configurar.service';
import { agoraNoFuso, diaEMes, linhaDoAcompanhado, linhasDaRetomada, textoDasTentativas } from './estado-da-ia';
import { InicioPage } from './inicio.page';
import { InicioDoCliente } from './inicio.service';
import { PAINEL_DE_OPERACAO, PainelDoCliente, PainelDoClienteService } from './painel-do-cliente.service';
import { ROTULO_DO_COMO_RESPONDE } from './rotulos-do-cliente';

@Component({ template: '' })
class Vazio {}

const NUMERO: Numero = {
  id: 7,
  instancia: 'atend-qa3-1',
  apelido: 'Recepção',
  telefone: '5500000000007',
  status: 'conectado',
  status_em: '2026-10-15T10:00:00',
  principal: true,
  ativo: true,
  destino_padrao: null,
  conversas: 0,
};

const MOTIVOS: MotivoIa[] = [
  'inativo',
  'desconectado',
  'comandos',
  'desligado',
  'sombra',
  'sem_servicos',
  'sem_provedor',
  'limite',
  'limite_hora',
  'dentro_do_horario',
  'ia_primeiro',
  'humano_primeiro',
  'fora_do_horario',
  'fora_do_horario_sem_horario',
];

function painel(motivo: MotivoIa, extra: Partial<PainelDoCliente> = {}, frase?: string): PainelDoCliente {
  return {
    ...PAINEL_DE_OPERACAO,
    modo: 'cliente',
    cliente: { nome: 'Negócio Exemplo', nome_exibicao: null, tem_logo: false },
    responsavel: true,
    menu: ['inicio', 'configurar', 'whatsapp', 'relatorios', 'indicadores'],
    primeiros_passos: [{ passo: 'instrucoes', feito: true }],
    ia_por_numero: [
      {
        numero_id: 7,
        apelido: 'Recepção',
        principal: true,
        conexao: 'conectado',
        com_servicos: true,
        responde: motivo === 'ia_primeiro',
        motivo,
        ...(frase === undefined ? {} : { frase }),
      } as NonNullable<PainelDoCliente['ia_por_numero']>[number],
    ],
    ...extra,
  };
}

const CONFIG: AtendimentoDoCliente = {
  como_responde: 'ia_primeiro',
  instrucoes: 'Fale com carinho',
  informacoes: '## Serviços e preços\nLimpeza: R$ 150',
  horario: { seg: [['08:00', '12:00']] },
  fuso: 'America/Sao_Paulo',
  mensagem_ao_passar: 'Já chamo a equipe',
  avisar_sem_resposta_min: 15,
  retomada: null,
};

const INICIO: InicioDoCliente = {
  periodo: { desde: '2026-10-09', ate: '2026-10-15' },
  atendidas: 20,
  fora_do_horario: 7,
  primeira_resposta_mediana_s: 60,
  esperando_agora: 0,
  sem_resposta_agora: 0,
  passadas_para_a_equipe: 0,
  passadas_em_conversas: 0,
  ia_pausada_no_periodo: false,
  anterior: { atendidas: 10, fora_do_horario: 2, primeira_resposta_mediana_s: 90, existe: true },
  retomadas: null,
  proximos_passos: null,
};

let http: HttpTestingController;

function preparar(p: PainelDoCliente): void {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [provideRouter([{ path: '**', component: Vazio }]), provideHttpClient(), provideHttpClientTesting()],
  });
  http = TestBed.inject(HttpTestingController);
  TestBed.inject(PainelDoClienteService).painel.set(p);
}

afterEach(() => {
  localStorage.clear();
  TestBed.resetTestingModule();
});

async function abrirConfigurar(p: PainelDoCliente, config: AtendimentoDoCliente): Promise<{ el: HTMLElement; fixture: ComponentFixture<ConfigurarPage> }> {
  preparar(p);
  const fixture = TestBed.createComponent(ConfigurarPage);
  fixture.detectChanges();
  await estabilizar(fixture, 2);
  http.expectOne('/api/numeros').flush([NUMERO]);
  await estabilizar(fixture, 2);
  http.expectOne('/api/cliente/atendimento/7').flush(config);
  await estabilizar(fixture);
  return { el: fixture.nativeElement as HTMLElement, fixture };
}

async function abrirInicio(p: PainelDoCliente, inicio: InicioDoCliente) {
  preparar(p);
  const fixture = TestBed.createComponent(InicioPage);
  fixture.detectChanges();
  await estabilizar(fixture, 2);
  for (const r of http.match((x) => x.url === '/api/cliente/inicio')) r.flush(inicio);
  await estabilizar(fixture);
  return { el: fixture.nativeElement as HTMLElement, fixture };
}

function digitar(el: HTMLElement, seletor: string, valor: string): void {
  const campo = el.querySelector(seletor) as HTMLTextAreaElement;
  campo.value = valor;
  campo.dispatchEvent(new Event('input', { bubbles: true }));
}

const PROIBIDO = /\bDesligado\b|\bmodo\b/i;

describe('QA CAX11.2/CAX11.3: o término do acompanhado nos limites do relógio', () => {
  const ATE = '2026-12-15T10:00:00'; // hora de Brasília

  it('um segundo antes do término (Brasília) ainda vale; exatamente no término já venceu', () => {
    const antes = new Date('2026-12-15T12:59:59Z'); // 09:59:59 em Brasília
    const exato = new Date('2026-12-15T13:00:00Z'); // 10:00:00 em Brasília
    expect(linhaDoAcompanhado(ATE, 'America/Sao_Paulo', antes)).toContain('Termina em 15/12 ou quando você pedir.');
    expect(linhaDoAcompanhado(ATE, 'America/Sao_Paulo', exato)).toContain('Termina quando a equipe concluir o acompanhamento.');
    expect(linhaDoAcompanhado(ATE, 'America/Sao_Paulo', new Date('2026-12-15T13:00:01Z'))).toContain('Termina quando a equipe concluir');
  });

  it('o mesmo instante em UTC e em Brasília não muda o veredito (o fuso do número manda, não o do navegador)', () => {
    // 11/12 23:30 UTC = 11/12 20:30 em Brasília: vale nos dois; 15/12 12:00 UTC = 09:00 em Brasília: ainda vale; 15/12 14:00 UTC = 11:00: venceu
    expect(linhaDoAcompanhado(ATE, 'America/Sao_Paulo', new Date('2026-12-11T23:30:00Z'))).toContain('Termina em 15/12');
    expect(linhaDoAcompanhado(ATE, 'America/Sao_Paulo', new Date('2026-12-15T12:00:00Z'))).toContain('Termina em 15/12');
    expect(linhaDoAcompanhado(ATE, 'America/Sao_Paulo', new Date('2026-12-15T14:00:00Z'))).toContain('Termina quando a equipe concluir');
  });

  it('o término vem no fuso do número: em Tóquio o mesmo instante já é o dia seguinte e a data mostrada é a que o servidor mandou', () => {
    // o servidor manda o término já convertido: 15/12 23:30 de Brasília é 16/12 11:30 em Tóquio
    const ateEmToquio = '2026-12-16T11:30:00';
    const antes = new Date('2026-12-16T02:29:59Z'); // 11:29:59 em Tóquio
    const depois = new Date('2026-12-16T02:30:00Z'); // 11:30:00 em Tóquio
    expect(linhaDoAcompanhado(ateEmToquio, 'Asia/Tokyo', antes)).toContain('Termina em 16/12');
    expect(linhaDoAcompanhado(ateEmToquio, 'Asia/Tokyo', depois)).toContain('Termina quando a equipe concluir');
  });

  it('meia-noite: a hora 00 nunca vira 24 e a comparação de texto não quebra na virada do dia', () => {
    expect(agoraNoFuso('America/Sao_Paulo', new Date('2026-12-08T03:00:00Z'))).toBe('2026-12-08T00:00:00');
    expect(agoraNoFuso('America/Sao_Paulo', new Date('2026-12-08T02:59:59Z'))).toBe('2026-12-07T23:59:59');
    expect(linhaDoAcompanhado('2026-12-08T00:00:01', 'America/Sao_Paulo', new Date('2026-12-08T03:00:00Z'))).toContain('Termina em 08/12');
  });

  it('virada do ano e 29 de fevereiro formatam dd/mm sem deslocar o dia', () => {
    expect(diaEMes('2027-01-04T23:59:59')).toBe('04/01');
    expect(diaEMes('2028-02-29T00:00:00')).toBe('29/02');
    expect(diaEMes('2026-12-31T23:59:59')).toBe('31/12');
  });

  it('fuso inválido, vazio ou hostil cai em Brasília sem estourar', () => {
    for (const fuso of ['Marte/Fobos', '', '   ', 'UTC+99', '../../etc', "'; DROP TABLE--"]) {
      expect(() => agoraNoFuso(fuso, new Date('2026-12-08T13:00:00Z')), fuso).not.toThrow();
      expect(agoraNoFuso(fuso, new Date('2026-12-08T13:00:00Z')), fuso).toBe('2026-12-08T10:00:00');
      expect(linhaDoAcompanhado(ATE, fuso, new Date('2026-12-08T13:00:00Z')), fuso).toContain('15/12');
    }
  });

  it('término ilegível, vazio ou de outro formato é tratado como sem data (nunca "Termina em undefined/null")', () => {
    for (const ate of [null, undefined, '', 'amanhã', '15/12/2026', '2026-13-45T99:99:99', '0000-00-00', '  2026-12-15T10:00:00']) {
      const linha = linhaDoAcompanhado(ate, 'America/Sao_Paulo', new Date('2026-12-08T13:00:00Z'));
      expect(linha, String(ate)).not.toMatch(/undefined|null|NaN/);
      expect(linha, String(ate)).not.toMatch(/aprov/i);
    }
    expect(linhaDoAcompanhado('amanhã', 'America/Sao_Paulo', new Date())).toContain('Termina quando a equipe concluir');
    expect(linhaDoAcompanhado('', 'America/Sao_Paulo', new Date())).toContain('Termina quando a equipe concluir');
  });

  it('data absurdamente distante e data no ano 0001 não quebram', () => {
    expect(linhaDoAcompanhado('9999-12-31T23:59:59', 'America/Sao_Paulo', new Date('2026-12-08T13:00:00Z'))).toContain('Termina em 31/12');
    expect(linhaDoAcompanhado('0001-01-01T00:00:00', 'America/Sao_Paulo', new Date('2026-12-08T13:00:00Z'))).toContain('Termina quando a equipe concluir');
  });
});

describe('QA CAX11.5/CAX11.6: textos da retomada nas bordas', () => {
  const R = (r: Partial<RetomadaDoCliente> = {}): RetomadaDoCliente => ({ estado: 'ligada', tentativas_dias: [1, 3, 7], enviadas_30_dias: 4, responderam_30_dias: 2, ...r });

  it('uma tentativa, vazio, só dia 1, grandes e repetidas', () => {
    expect(textoDasTentativas([])).toBe('Nenhuma tentativa configurada.');
    expect(textoDasTentativas([1])).toBe('1 dia depois da última mensagem');
    expect(textoDasTentativas([2])).toBe('2 dias depois da última mensagem');
    expect(textoDasTentativas([1, 2])).toBe('1 e 2 dias depois da última mensagem');
    expect(textoDasTentativas([30, 60, 90])).toBe('30, 60 e 90 dias depois da última mensagem');
    expect(textoDasTentativas([1, 3, 7])).toBe('1, 3 e 7 dias depois da última mensagem');
  });

  it('singular e plural: 1 cliente recebeu, 1 respondeu, 0 e 0', () => {
    expect(linhasDaRetomada(R({ enviadas_30_dias: 1, responderam_30_dias: 1 }))[2]).toBe('Nos últimos 30 dias, em todos os seus números: 1 cliente recebeu, 1 respondeu');
    expect(linhasDaRetomada(R({ enviadas_30_dias: 0, responderam_30_dias: 0 }))[2]).toBe('Nos últimos 30 dias, em todos os seus números: 0 clientes receberam, 0 responderam');
    expect(linhasDaRetomada(R({ enviadas_30_dias: 1_000_000, responderam_30_dias: 999_999 }))[2]).toContain('1000000 clientes receberam, 999999 responderam');
  });

  it('pausada diz a frase de segurança e mantém "Para mudar, fale com a gente."; nenhum estado fala em "colaborador" nem em termos internos', () => {
    for (const estado of ['ligada', 'pausada', 'desligada'] as const) {
      const linhas = linhasDaRetomada(R({ estado }));
      expect(linhas.at(-1)).toBe('Para mudar, fale com a gente.');
      expect(linhas.join(' ')).not.toMatch(/falhas|retomada_config|apos_dias|tentativas_json|undefined|null|NaN/);
    }
    expect(linhasDaRetomada(R({ estado: 'pausada' }))[0]).toContain('Pausada por segurança');
  });

  it('a aba Retomada em cada estado só lê: nenhum campo, botão, link de edição nem Salvar', async () => {
    for (const estado of ['ligada', 'pausada', 'desligada'] as const) {
      const { el, fixture } = await abrirConfigurar(painel('ia_primeiro'), { ...CONFIG, retomada: R({ estado }) });
      (el.querySelector('[data-etapa="retomada"]') as HTMLElement).click();
      await estabilizar(fixture);
      const passo = el.querySelector('[data-passo="retomada"]') as HTMLElement;
      expect(passo, estado).not.toBeNull();
      expect(passo.querySelector('input, textarea, select, button, a, [contenteditable]'), estado).toBeNull();
      expect(el.querySelector('[data-salvar]'), estado).toBeNull();
      expect(el.querySelector('[data-descartar]'), estado).toBeNull();
      expect(texto(passo), estado).toContain('Para mudar, fale com a gente.');
      fixture.destroy();
      expect(http.match((r) => r.method !== 'GET').length, estado).toBe(0);
      TestBed.resetTestingModule();
    }
  });

  it('a aba Retomada no "Ver como" em modo ver continua só leitura e sem requisição de escrita', async () => {
    const { el, fixture } = await abrirConfigurar(painel('ia_primeiro', { ver_como: { modo: 'ver' } }), { ...CONFIG, retomada: R() });
    (el.querySelector('[data-etapa="retomada"]') as HTMLElement).click();
    await estabilizar(fixture);
    expect(el.querySelector('[data-passo="retomada"] button')).toBeNull();
    expect(http.match((r) => r.method !== 'GET').length).toBe(0);
    fixture.destroy();
  });
});

describe('QA CAX13.6: o Salvar do Configurar', () => {
  it('mudar e voltar ao texto original deixa o Salvar desabilitado de novo', async () => {
    const { el, fixture } = await abrirConfigurar(painel('ia_primeiro'), CONFIG);
    (el.querySelector('[data-etapa="mensagens"]') as HTMLElement).click();
    await estabilizar(fixture);
    digitar(el, '#cfg-passar', 'Outra mensagem');
    await estabilizar(fixture);
    expect((el.querySelector('[data-salvar]') as HTMLButtonElement).disabled).toBe(false);
    digitar(el, '#cfg-passar', CONFIG.mensagem_ao_passar);
    await estabilizar(fixture);
    expect((el.querySelector('[data-salvar]') as HTMLButtonElement).disabled).toBe(true);
    fixture.destroy();
  });

  it('depois de salvar, o Salvar volta a ficar desabilitado (nada mais a gravar)', async () => {
    const { el, fixture } = await abrirConfigurar(painel('ia_primeiro'), CONFIG);
    (el.querySelector('[data-etapa="mensagens"]') as HTMLElement).click();
    await estabilizar(fixture);
    digitar(el, '#cfg-passar', 'Outra mensagem');
    await estabilizar(fixture);
    (el.querySelector('[data-salvar]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    const put = http.expectOne((r) => r.method === 'PUT' && r.url === '/api/cliente/atendimento/7');
    put.flush({ ...CONFIG, mensagem_ao_passar: 'Outra mensagem' });
    for (const r of http.match(() => true)) r.flush({});
    await estabilizar(fixture);
    expect((el.querySelector('[data-salvar]') as HTMLButtonElement).disabled).toBe(true);
    fixture.destroy();
  });

  it('clique duplo rápido em Salvar manda um PUT só', async () => {
    const { el, fixture } = await abrirConfigurar(painel('ia_primeiro'), CONFIG);
    (el.querySelector('[data-etapa="mensagens"]') as HTMLElement).click();
    await estabilizar(fixture);
    digitar(el, '#cfg-passar', 'Outra mensagem');
    await estabilizar(fixture);
    const botao = el.querySelector('[data-salvar]') as HTMLButtonElement;
    botao.click();
    botao.click();
    await estabilizar(fixture);
    expect(http.match((r) => r.method === 'PUT').length).toBe(1);
    fixture.destroy();
  });

  it('no "Ver como" em modo ver, o Salvar fica desabilitado em todas as etapas com campo e nenhum PUT sai', async () => {
    const { el, fixture } = await abrirConfigurar(painel('ia_primeiro', { ver_como: { modo: 'ver' } }), CONFIG);
    for (const etapa of ['como', 'sabe', 'horario', 'mensagens']) {
      (el.querySelector(`[data-etapa="${etapa}"]`) as HTMLElement).click();
      await estabilizar(fixture);
      const salvar = el.querySelector('[data-salvar]') as HTMLButtonElement | null;
      if (salvar) {
        expect(salvar.disabled, etapa).toBe(true);
        salvar.click();
      }
    }
    await estabilizar(fixture);
    expect(http.match((r) => r.method === 'PUT' || r.method === 'POST').length).toBe(0);
    fixture.destroy();
  });
});

describe('QA CAX10.4: nenhuma palavra proibida em nenhum motivo, mesmo sem a frase do servidor', () => {
  it('Início renderiza cada motivo (com e sem frase) sem "Desligado" nem "modo"', async () => {
    for (const motivo of MOTIVOS) {
      for (const frase of [undefined, '']) {
        const { el, fixture } = await abrirInicio(painel(motivo, {}, frase), INICIO);
        expect(texto(el), `${motivo} frase=${String(frase)}`).not.toMatch(PROIBIDO);
        fixture.destroy();
        TestBed.resetTestingModule();
      }
    }
  });

  it('Configurar renderiza cada motivo sem frase do servidor, mostra a linha de estado e não usa "Desligado" nem "modo"', async () => {
    for (const motivo of MOTIVOS) {
      const como = motivo === 'sombra' ? 'acompanhado' : motivo === 'desligado' ? 'desligado' : 'ia_primeiro';
      const { el, fixture } = await abrirConfigurar(painel(motivo), { ...CONFIG, como_responde: como as AtendimentoDoCliente['como_responde'] });
      expect(texto(el.querySelector('[data-passo="como"]')), motivo).not.toMatch(PROIBIDO);
      expect(texto(el.querySelector('[data-estado-da-ia]')), motivo).not.toMatch(/undefined|null/);
      fixture.destroy();
      TestBed.resetTestingModule();
    }
  });

  it('os rótulos fixos de "Como responde" não dizem "Desligado" nem "modo"', () => {
    for (const [chave, r] of Object.entries(ROTULO_DO_COMO_RESPONDE)) {
      expect(`${r.titulo} ${r.texto}`, chave).not.toMatch(PROIBIDO);
    }
  });
});
