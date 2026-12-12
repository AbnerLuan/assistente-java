// Spec I, I4: a base da IA em seções (CAI4.3 e CAI4.4 no front): o formato do texto, a etapa "O que a IA sabe" e o passo "Contar à IA sobre o seu negócio" do Início.
// Componentes reais, API simulada, dados sintéticos.
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Numero } from '../core/api';
import { estabilizar, texto } from '../test/spec40';
import { comporBase, lerBase, preenchida, vazia } from './base-da-ia';
import { ConfigurarPage } from './configurar.page';
import { AtendimentoDoCliente } from './configurar.service';
import { InicioPage } from './inicio.page';
import { InicioDoCliente } from './inicio.service';
import { PAINEL_DE_OPERACAO, PainelDoCliente, PainelDoClienteService } from './painel-do-cliente.service';

@Component({ template: '' })
class Vazio {}

const NUMERO: Numero = {
  id: 7,
  instancia: 'atend-i4-1',
  apelido: 'WhatsApp do negócio',
  telefone: '5500000000007',
  status: 'conectado',
  status_em: '2026-10-15T10:00:00',
  principal: false,
  ativo: true,
  destino_padrao: null,
  conversas: 0,
};

const CONFIG: AtendimentoDoCliente = {
  como_responde: 'ia_primeiro',
  instrucoes: 'Fale com carinho',
  informacoes: '',
  horario: { seg: [['08:00', '12:00']] },
  fuso: 'America/Sao_Paulo',
  mensagem_ao_passar: 'Já chamo a equipe',
  avisar_sem_resposta_min: 15,
};

const INICIO: InicioDoCliente = {
  periodo: { desde: '2026-10-09', ate: '2026-10-15' },
  atendidas: 0,
  fora_do_horario: 0,
  primeira_resposta_mediana_s: null,
  esperando_agora: 0,
  sem_resposta_agora: 0,
  passadas_para_a_equipe: 0,
  anterior: { atendidas: 0, fora_do_horario: 0, primeira_resposta_mediana_s: null },
  retomadas: null,
  proximos_passos: null,
};

function painel(passos: PainelDoCliente['primeiros_passos']): PainelDoCliente {
  return {
    ...PAINEL_DE_OPERACAO,
    modo: 'cliente',
    cliente: { nome: 'Negócio Exemplo', nome_exibicao: null, tem_logo: false },
    responsavel: true,
    menu: ['inicio', 'configurar', 'whatsapp'],
    primeiros_passos: passos,
    // U4: o aviso de "sem serviços" é do número que se configura (o 7), não do cliente inteiro
    ia_por_numero: [
      {
        numero_id: 7,
        apelido: 'Recepção',
        principal: true,
        conexao: 'conectado',
        com_servicos: passos?.find((p) => p.passo === 'base')?.feito !== false,
        responde: true,
        motivo: 'ia_primeiro',
        frase: 'Sim: IA primeiro',
      },
    ],
  };
}

let http: HttpTestingController;

function preparar(passos: PainelDoCliente['primeiros_passos']): void {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [provideRouter([{ path: '**', component: Vazio }]), provideHttpClient(), provideHttpClientTesting()],
  });
  http = TestBed.inject(HttpTestingController);
  TestBed.inject(PainelDoClienteService).painel.set(painel(passos));
}

async function abrirConfigurar(config: AtendimentoDoCliente): Promise<{ el: HTMLElement; fixture: ComponentFixture<ConfigurarPage> }> {
  const fixture = TestBed.createComponent(ConfigurarPage);
  fixture.detectChanges();
  await estabilizar(fixture, 2);
  http.expectOne('/api/numeros').flush([NUMERO]);
  await estabilizar(fixture, 2);
  http.expectOne('/api/cliente/atendimento/7').flush(config);
  await estabilizar(fixture);
  return { el: fixture.nativeElement as HTMLElement, fixture };
}

function digitar(el: HTMLElement, seletor: string, valor: string): void {
  const campo = el.querySelector(seletor) as HTMLTextAreaElement;
  campo.value = valor;
  campo.dispatchEvent(new Event('input', { bubbles: true }));
}

afterEach(() => localStorage.clear());

describe('Base da IA em seções (spec I, I4)', () => {
  it('CAI4.4: as seções saem na ordem definida, só as preenchidas, cada uma com o título', () => {
    const texto = comporBase({ ...vazia(), outras: 'Aberto de segunda a sexta', servicos: 'Limpeza: R$ 150', pagamento: 'Pix', perguntas: 'A avaliação é grátis' });
    expect(texto).toBe(
      '## Serviços e preços\nLimpeza: R$ 150\n\n## Perguntas frequentes\nA avaliação é grátis\n\n## Formas de pagamento\nPix\n\n## Outras informações\nAberto de segunda a sexta',
    );
  });

  it('o texto de volta vira as mesmas seções; texto sem título e títulos do modelo não se perdem', () => {
    expect(lerBase(comporBase({ ...vazia(), servicos: 'A', endereco: 'B' }))).toEqual({ ...vazia(), servicos: 'A', endereco: 'B' });
    expect(lerBase('Texto solto de antes').outras).toBe('Texto solto de antes');
    const modelo = lerBase('## Serviços e preços (a partir de)\nLimpeza\n\n## Perguntas frequentes\nQuanto?\n\n## Endereço e horário\nRua X');
    expect(modelo.servicos).toBe('Limpeza');
    expect(modelo.endereco).toBe('Rua X');
    expect(modelo.perguntas).toBe('Quanto?');
  });

  it('"preenchida" não conta vazio nem marcador a escrever', () => {
    expect(preenchida('')).toBe(false);
    expect(preenchida('- [A JU ESCREVE: procedimento 1]: R$ [valor]')).toBe(false);
    expect(preenchida('Limpeza de pele: R$ 150')).toBe(true);
  });

  it('CAI4.3: a etapa mostra as cinco seções com exemplo como dica (placeholder), contador e o aviso de que sem serviços a IA não responde', async () => {
    preparar([
      { passo: 'base', feito: false },
      { passo: 'instrucoes', feito: true },
    ]);
    const { el, fixture } = await abrirConfigurar(CONFIG);
    // a base ainda sem serviços deixa a configuração guiada: o "Continuar" leva à etapa "O que a IA sabe"
    (el.querySelector('[data-continuar]') as HTMLElement).click();
    await estabilizar(fixture);
    const secoes = Array.from(el.querySelectorAll('[data-secao]')).map((s) => s.getAttribute('data-secao'));
    expect(secoes).toEqual(['servicos', 'perguntas', 'endereco', 'pagamento', 'outras']);
    const servicos = el.querySelector('#cfg-secao-servicos') as HTMLTextAreaElement;
    expect(servicos.value).toBe('');
    expect(servicos.getAttribute('placeholder')).toContain('Limpeza de pele');
    expect(texto(el.querySelector('[data-secao="servicos"] [data-contador]'))).toBe('0/5000');
    expect(el.querySelector('[data-sem-servicos]')).not.toBeNull();
    digitar(el, '#cfg-secao-servicos', 'Limpeza de pele: R$ 150');
    await estabilizar(fixture);
    expect(texto(el.querySelector('[data-secao="servicos"] [data-contador]'))).toBe('23/5000');
    // o aviso segue o estado do servidor (o passo "base" do painel), não o que está digitado
    expect(el.querySelector('[data-sem-servicos]')).not.toBeNull();
    fixture.destroy();
  });

  it('CAI4.2: base sugerida pelo cadastro: a etapa conta como não salva, avisa "Confira e salve" e a resposta do PUT de outra etapa não apaga o texto', async () => {
    preparar([{ passo: 'instrucoes', feito: true }]);
    const { el, fixture } = await abrirConfigurar({ ...CONFIG, informacoes: '## Serviços e preços\nLimpeza de pele: R$ 150', base_sugerida: true });
    (el.querySelector('[data-etapa="sabe"]') as HTMLElement).click();
    await estabilizar(fixture);
    expect((el.querySelector('#cfg-secao-servicos') as HTMLTextAreaElement).value).toBe('Limpeza de pele: R$ 150');
    expect(texto(el.querySelector('[data-base-sugerida]'))).toContain('Confira e salve: a IA só responde depois de salvar');
    // sugerida = alteração não salva: trocar de etapa pergunta antes
    (el.querySelector('[data-etapa="horario"]') as HTMLElement).click();
    await estabilizar(fixture);
    expect(el.querySelector('[data-troca]')).not.toBeNull();
    (el.querySelector('[data-troca-descartar]') as HTMLElement).click();
    await estabilizar(fixture);
    // descartar não apaga a sugestão: ela continua na tela e continua não salva
    (el.querySelector('[data-etapa="sabe"]') as HTMLElement).click();
    await estabilizar(fixture);
    expect((el.querySelector('#cfg-secao-servicos') as HTMLTextAreaElement).value).toBe('Limpeza de pele: R$ 150');
    // salvar outra etapa: a resposta do servidor (sem o texto sugerido) não apaga a tela
    (el.querySelector('[data-etapa="mensagens"]') as HTMLElement).click();
    await estabilizar(fixture);
    (el.querySelector('[data-troca-descartar]') as HTMLElement)?.click();
    await estabilizar(fixture);
    (el.querySelector('[data-etapa="mensagens"]') as HTMLElement).click();
    await estabilizar(fixture);
    // O Salvar só habilita com alteração na etapa (spec X lote 3, CAX13.6)
    const mensagem = el.querySelector('#cfg-passar') as HTMLTextAreaElement;
    mensagem.value = 'Já te retorno.';
    mensagem.dispatchEvent(new Event('input'));
    await estabilizar(fixture);
    (el.querySelector('[data-salvar]') as HTMLElement).click();
    const r = http.expectOne('/api/cliente/atendimento/7');
    expect(Object.keys(r.request.body)).not.toContain('informacoes');
    r.flush({ ...CONFIG, informacoes: '' });
    await estabilizar(fixture);
    http.match('/api/cliente/painel').forEach((p) => p.flush(painel([{ passo: 'instrucoes', feito: true }])));
    await estabilizar(fixture);
    (el.querySelector('[data-etapa="sabe"]') as HTMLElement).click();
    await estabilizar(fixture);
    expect((el.querySelector('#cfg-secao-servicos') as HTMLTextAreaElement).value).toBe('Limpeza de pele: R$ 150');
    expect(el.querySelector('[data-base-sugerida]')).not.toBeNull();
    // salvar a etapa: grava o texto e o aviso some
    (el.querySelector('[data-salvar]') as HTMLElement).click();
    const r2 = http.expectOne('/api/cliente/atendimento/7');
    expect(r2.request.body.informacoes).toBe('## Serviços e preços\nLimpeza de pele: R$ 150');
    r2.flush({ ...CONFIG, informacoes: r2.request.body.informacoes });
    await estabilizar(fixture);
    http.match('/api/cliente/painel').forEach((p) => p.flush(painel([])));
    await estabilizar(fixture);
    expect(el.querySelector('[data-base-sugerida]')).toBeNull();
    fixture.destroy();
  });

  it('CAI4.4: "Salvar" da etapa grava o texto composto na ordem definida, só os campos da etapa', async () => {
    preparar([{ passo: 'instrucoes', feito: true }]);
    const { el, fixture } = await abrirConfigurar(CONFIG);
    (el.querySelector('[data-etapa="sabe"]') as HTMLElement).click();
    await estabilizar(fixture);
    digitar(el, '#cfg-secao-outras', 'Aberto de segunda a sexta');
    digitar(el, '#cfg-secao-servicos', 'Limpeza de pele: R$ 150');
    await estabilizar(fixture);
    (el.querySelector('[data-salvar]') as HTMLElement).click();
    const r = http.expectOne('/api/cliente/atendimento/7');
    expect(r.request.method).toBe('PUT');
    expect(r.request.body).toEqual({
      instrucoes: 'Fale com carinho',
      informacoes: '## Serviços e preços\nLimpeza de pele: R$ 150\n\n## Outras informações\nAberto de segunda a sexta',
    });
    r.flush({ ...CONFIG, informacoes: r.request.body.informacoes });
    await estabilizar(fixture);
    http.match('/api/cliente/painel').forEach((p) => p.flush(painel([])));
    expect(el.querySelector('[data-salvo]')).not.toBeNull();
    fixture.destroy();
  });

  it('CAI4.3: o Início aponta "Contar à IA sobre o seu negócio" como o próximo passo, direto na etapa', async () => {
    preparar([
      { passo: 'termo', feito: true },
      { passo: 'conectar', feito: true },
      { passo: 'base', feito: false },
      { passo: 'instrucoes', feito: false },
      { passo: 'teste', feito: false },
    ]);
    const fixture = TestBed.createComponent(InicioPage);
    fixture.detectChanges();
    await estabilizar(fixture, 2);
    http.expectOne((r) => r.url === '/api/cliente/inicio').flush(INICIO);
    await estabilizar(fixture);
    const el = fixture.nativeElement as HTMLElement;
    const passo = el.querySelector('[data-passo="base"]') as HTMLElement;
    expect(texto(passo.querySelector('.inicio-passo__titulo'))).toBe('Contar à IA sobre o seu negócio');
    const botao = passo.querySelector('[data-acao-do-passo]') as HTMLAnchorElement;
    expect(botao.classList.contains('otz-botao')).toBe(true);
    expect(botao.getAttribute('href')).toBe('/cliente/configurar?etapa=sabe');
    fixture.destroy();
  });
});
