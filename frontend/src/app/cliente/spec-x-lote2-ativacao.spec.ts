// Spec X, lote 2 (X5 a X9): a ativação feita pela equipe no Início do cliente, o estado vazio único antes de conectar, o Plano em teste sem cobrança ativa, Minha conta e o cadastro.
// Componentes reais, API simulada, dados sintéticos.
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { EtapaDaAtivacao } from '../core/api';
import { soSemSessaoGuard } from '../core/so-sem-sessao.guard';
import { estabilizar, texto } from '../test/spec40';
import { ConfigurarPage } from './configurar.page';
import { ConversasPage } from './conversas.page';
import { faltantesDoBloco } from './dados-cadastrais';
import { ativacaoConcluida, marcadaPara } from './etapas-da-ativacao';
import { IndicadoresDoClientePage } from './indicadores/indicadores-do-cliente.page';
import { InicioPage } from './inicio.page';
import { PAINEL_DE_OPERACAO, PainelDoCliente, PainelDoClienteService } from './painel-do-cliente.service';
import { PlanoPage } from './plano.page';

@Component({ template: '' })
class Vazio {}

const LISTA = (estados: Partial<Record<EtapaDaAtivacao['etapa'], EtapaDaAtivacao['estado']>>, conversa?: string): EtapaDaAtivacao[] =>
  (
    [
      'cadastro_aprovado',
      'servicos_conferidos',
      'conversa_de_ativacao',
      'whatsapp_conectado',
      'primeira_semana_acompanhada',
      'ia_respondendo',
    ] as const
  ).map((etapa) => ({
    etapa,
    estado: estados[etapa] ?? 'falta',
    ...(etapa === 'conversa_de_ativacao' && conversa ? { marcada_para: conversa } : {}),
  }));

const PAINEL: PainelDoCliente = {
  ...PAINEL_DE_OPERACAO,
  modo: 'cliente',
  cliente: { nome: 'Clínica Exemplo', nome_exibicao: null, tem_logo: false },
  responsavel: true,
  menu: ['inicio', 'indicadores', 'conversas', 'configurar', 'whatsapp', 'plano', 'conta'],
  primeiros_passos: [
    { passo: 'termo', feito: true },
    { passo: 'conectar', feito: false },
  ],
  suporte: { whatsapp: '5500000000000', link: 'https://wa.me/5500000000000?text=Ol%C3%A1' },
};
const EM_ATIVACAO: PainelDoCliente = { ...PAINEL, ativacao: LISTA({ cadastro_aprovado: 'feito' }) };

let http: HttpTestingController;

function preparar(painel: PainelDoCliente): void {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [provideRouter([{ path: '**', component: Vazio }]), provideHttpClient(), provideHttpClientTesting()],
  });
  http = TestBed.inject(HttpTestingController);
  TestBed.inject(PainelDoClienteService).painel.set(painel);
}

afterEach(() => localStorage.clear());

describe('CAXL2.1 a CAXL2.3: o Início durante a ativação', () => {
  async function abrirInicio(painel: PainelDoCliente) {
    preparar(painel);
    const fixture = TestBed.createComponent(InicioPage);
    fixture.detectChanges();
    await estabilizar(fixture, 2);
    return { el: fixture.nativeElement as HTMLElement, fixture };
  }

  it('conta aprovada sem WhatsApp: título, as seis etapas e um botão só, sem link para tela bloqueada', async () => {
    const { el, fixture } = await abrirInicio(EM_ATIVACAO);
    expect(texto(el.querySelector('[data-saudacao-da-ativacao]'))).toBe('Estamos configurando o seu atendimento');
    const etapas = Array.from(el.querySelectorAll('[data-etapa]'));
    expect(etapas.map((e) => e.getAttribute('data-etapa'))).toEqual([
      'cadastro_aprovado',
      'servicos_conferidos',
      'conversa_de_ativacao',
      'whatsapp_conectado',
      'primeira_semana_acompanhada',
      'ia_respondendo',
    ]);
    expect(etapas.map((e) => e.getAttribute('data-estado'))).toEqual(['feito', 'falta', 'falta', 'falta', 'falta', 'falta']);
    expect(texto(el.querySelector('[data-apoio="whatsapp_conectado"]'))).toBe('Você lê o código na conversa de ativação');
    expect(texto(el.querySelector('[data-apoio="conversa_de_ativacao"]'))).toBe('Vamos te chamar no WhatsApp para marcar');
    const falar = el.querySelectorAll('[data-falar-com-a-gente]');
    expect(falar.length).toBe(1);
    expect(texto(falar[0])).toBe('Falar com a gente');
    expect(falar[0].getAttribute('href')).toBe('https://wa.me/5500000000000?text=Ol%C3%A1');
    const links = Array.from(el.querySelectorAll('a')).map((a) => a.getAttribute('href') ?? a.getAttribute('ng-reflect-router-link') ?? '');
    for (const proibido of ['/cliente/configurar', '/cliente/conversas', '/cliente/indicadores', '/cliente/whatsapp']) {
      expect(links.some((l) => l.includes(proibido)), proibido).toBe(false);
    }
    expect(el.querySelector('[data-primeiros-passos]')).toBeNull();
    http.expectNone('/api/cliente/uso');
    fixture.destroy();
  });

  it('com a equipe tendo marcado serviços e a conversa: mostra feita e "Marcada para dd/mm às hh:mm"', async () => {
    const { el, fixture } = await abrirInicio({
      ...PAINEL,
      ativacao: LISTA({ cadastro_aprovado: 'feito', servicos_conferidos: 'feito', conversa_de_ativacao: 'andamento' }, '2026-12-10T17:30:00Z'),
    });
    expect(el.querySelector('[data-etapa="servicos_conferidos"]')?.getAttribute('data-estado')).toBe('feito');
    expect(texto(el.querySelector('[data-apoio="conversa_de_ativacao"]'))).toBe('Marcada para 10/12 às 14:30');
    fixture.destroy();
  });

  it('número conectado em modo acompanhado: WhatsApp feito e a primeira semana em andamento', async () => {
    const { el, fixture } = await abrirInicio({ ...PAINEL, ativacao: LISTA({ cadastro_aprovado: 'feito', whatsapp_conectado: 'feito', primeira_semana_acompanhada: 'andamento' }) });
    expect(el.querySelector('[data-etapa="whatsapp_conectado"]')?.getAttribute('data-estado')).toBe('feito');
    expect(el.querySelector('[data-etapa="primeira_semana_acompanhada"]')?.getAttribute('data-estado')).toBe('andamento');
    expect(texto(el.querySelector('[data-apoio="primeira_semana_acompanhada"]'))).toBe('A IA sugere, a equipe acompanha');
    fixture.destroy();
  });

  it('com a IA respondendo o painel não traz a lista e o Início volta ao normal', async () => {
    const { el, fixture } = await abrirInicio(PAINEL);
    expect(el.querySelector('[data-ativacao]')).toBeNull();
    expect(el.querySelector('[data-primeiros-passos]')).not.toBeNull();
    fixture.destroy();
  });

  it('as funções de apoio: a ativação termina na última etapa; a data vem no horário de Brasília', () => {
    expect(ativacaoConcluida(LISTA({ ia_respondendo: 'feito' }))).toBe(true);
    expect(ativacaoConcluida(LISTA({ whatsapp_conectado: 'feito' }))).toBe(false);
    expect(ativacaoConcluida(undefined)).toBe(false);
    expect(marcadaPara('2026-12-10T02:05:00Z')).toBe('Marcada para 09/12 às 23:05');
    expect(marcadaPara('lixo')).toBeNull();
  });
});

describe('CAXL2.5: o estado vazio único antes de conectar', () => {
  it('Conversas: a frase única, sem "Conectar WhatsApp" e sem filtros', async () => {
    preparar(EM_ATIVACAO);
    const fixture = TestBed.createComponent(ConversasPage);
    fixture.detectChanges();
    await estabilizar(fixture, 2);
    http.match((r) => r.url === '/api/numeros').forEach((r) => r.flush([]));
    http.match((r) => r.url === '/api/atendimento/conversas').forEach((r) => r.flush([]));
    await estabilizar(fixture);
    const el = fixture.nativeElement as HTMLElement;
    expect(texto(el.querySelector('[data-antes-de-conectar]'))).toBe('Aparece aqui depois que o seu WhatsApp for conectado na conversa de ativação');
    expect(el.querySelector('[data-conectar-whatsapp]')).toBeNull();
    expect(el.querySelector('[role="group"]')).toBeNull();
    fixture.destroy();
  });

  it('Indicadores: a frase única no lugar da grade de zeros', async () => {
    preparar(EM_ATIVACAO);
    const fixture = TestBed.createComponent(IndicadoresDoClientePage);
    fixture.detectChanges();
    await estabilizar(fixture, 2);
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('[data-antes-de-conectar]')).not.toBeNull();
    expect(el.querySelector('[data-cartao]')).toBeNull();
    fixture.destroy();
  });

  it('Configurar a IA: a frase única e, só para ler, o que a equipe já preencheu; sem Salvar e sem "Conectar WhatsApp"', async () => {
    preparar(EM_ATIVACAO);
    const fixture = TestBed.createComponent(ConfigurarPage);
    fixture.detectChanges();
    await estabilizar(fixture, 2);
    http.expectOne('/api/numeros').flush([
      { id: 7, instancia: 'atend-c2-1', apelido: 'WhatsApp da clínica', telefone: '5500000000007', status: 'desconectado', status_em: null, principal: true, ativo: true, destino_padrao: null, conversas: 0 },
    ]);
    await estabilizar(fixture, 2);
    for (const r of http.match('/api/cliente/atendimento/7')) {
      r.flush({ como_responde: 'desligado', instrucoes: 'Fale com carinho', informacoes: 'Limpeza de pele R$ 150', horario: null, fuso: 'America/Sao_Paulo', mensagem_ao_passar: '', avisar_sem_resposta_min: 10 });
    }
    await estabilizar(fixture);
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('[data-antes-de-conectar]')).not.toBeNull();
    expect(texto(el.querySelector('[data-leitura-informacoes]'))).toBe('Limpeza de pele R$ 150');
    expect(texto(el.querySelector('[data-leitura-instrucoes]'))).toBe('Fale com carinho');
    expect(el.querySelector('[data-salvar]')).toBeNull();
    expect(el.querySelector('textarea')).toBeNull();
    expect(texto(el)).not.toContain('Conectar WhatsApp');
    fixture.destroy();
  });

  it('com a lista ausente (a conta já responde) cada tela segue o seu aviso de sempre', async () => {
    preparar(PAINEL);
    const fixture = TestBed.createComponent(ConfigurarPage);
    fixture.detectChanges();
    await estabilizar(fixture, 2);
    http.expectOne('/api/numeros').flush([]);
    await estabilizar(fixture, 2);
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('[data-antes-de-conectar]')).toBeNull();
    expect(el.querySelector('[data-sem-numero]')).not.toBeNull();
    fixture.destroy();
  });
});

describe('CAXL2.6: Plano em teste', () => {
  const TESTE = {
    estado: 'teste',
    teste_ate: '2026-12-27',
    plano: 'Essencial',
    valor_centavos: 29700,
    proximo_vencimento: '2026-12-28',
    historico: [],
  };

  async function abrirPlano(painel: PainelDoCliente, cobranca: object) {
    preparar(painel);
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date(2026, 11, 3, 12));
    const fixture = TestBed.createComponent(PlanoPage);
    fixture.detectChanges();
    http.expectOne('/api/cliente/uso').flush({ mes: '2026-12', respostas_da_ia: 0, franquia: 3000, situacao: 'normal' });
    http.expectOne('/api/conta/cobranca').flush(cobranca);
    http.match('/api/conta/dados-cadastrais').forEach((r) => r.flush({}, { status: 404, statusText: 'Not Found' }));
    await estabilizar(fixture);
    return { el: fixture.nativeElement as HTMLElement, fixture };
  }

  afterEach(() => vi.useRealTimers());

  it('sem assinatura no Asaas: dia, fim, plano, valor e a frase da cobrança não ativada, sem data de cobrança', async () => {
    const { el, fixture } = await abrirPlano(PAINEL, { ...TESTE, cobranca_ativa: false });
    expect(texto(el.querySelector('[data-teste-ate]'))).toBe('Dia 6 de 30 · termina em 27/12');
    expect(texto(el.querySelector('[data-teste-plano]'))).toBe('Plano Essencial · R$ 297,00 por mês');
    expect(texto(el.querySelector('[data-cobranca-nao-ativada]'))).toBe('A cobrança ainda não foi ativada. A gente fala com você antes do fim do teste.');
    expect(el.querySelector('[data-primeira-cobranca]')).toBeNull();
    expect(el.querySelector('[data-vencimento]')).toBeNull();
    fixture.destroy();
  });

  it('com assinatura no Asaas: a data da primeira cobrança aparece', async () => {
    const { el, fixture } = await abrirPlano(PAINEL, { ...TESTE, cobranca_ativa: true });
    expect(texto(el.querySelector('[data-primeira-cobranca]'))).toContain('28/12/2026');
    expect(el.querySelector('[data-cobranca-nao-ativada]')).toBeNull();
    fixture.destroy();
  });

  it('no "Ver como" a equipe vê plano e valor do responsável, só para ler', async () => {
    const { el, fixture } = await abrirPlano({ ...PAINEL, responsavel: false, ver_como: { modo: 'ver' } }, { ...TESTE, cobranca_ativa: false });
    expect(texto(el.querySelector('[data-plano]'))).toBe('Essencial');
    expect(texto(el.querySelector('[data-valor]'))).toContain('297,00');
    fixture.destroy();
  });

  it('quem não é o responsável nem a equipe não vê plano nem valor', async () => {
    const { el, fixture } = await abrirPlano({ ...PAINEL, responsavel: false }, { estado: 'teste', teste_ate: '2026-12-27' });
    expect(el.querySelector('[data-assinatura]')).toBeNull();
    expect(el.querySelector('[data-teste-plano]')).toBeNull();
    fixture.destroy();
  });
});

describe('CAXL2.7: documento inválido', () => {
  it('o documento que falta e existe é "CPF ou CNPJ inválido"; sem documento segue "CPF" ou "CNPJ"', () => {
    expect(faltantesDoBloco('cobranca', ['documento'], 'fisica', '99999999999')).toEqual(['CPF ou CNPJ inválido']);
    expect(faltantesDoBloco('cobranca', ['documento'], 'fisica', null)).toEqual(['CPF']);
    expect(faltantesDoBloco('cobranca', ['documento'], 'juridica', '')).toEqual(['CNPJ']);
  });
});

describe('CAXL2.8: /cadastro com sessão', () => {
  const rodar = () => TestBed.runInInjectionContext(() => soSemSessaoGuard({} as never, {} as never));

  beforeEach(() => {
    localStorage.clear();
  });

  it('sem sessão o cadastro abre', () => {
    TestBed.configureTestingModule({ providers: [provideRouter([{ path: '**', component: Vazio }]), provideHttpClient(), provideHttpClientTesting()] });
    expect(rodar()).toBe(true);
  });

  it('quem tem sessão vai para a raiz (o próprio painel), sem deixar o cadastro no histórico', () => {
    localStorage.setItem('assistente.token', 'tok');
    localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
    TestBed.configureTestingModule({ providers: [provideRouter([{ path: '**', component: Vazio }]), provideHttpClient(), provideHttpClientTesting()] });
    const r = rodar() as unknown as { redirectTo: { toString(): string } };
    expect(r.redirectTo.toString()).toBe('/');
  });
});
