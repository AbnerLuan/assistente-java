// Spec W, entrega W3: casco e telas de conta (CAW3.1 a CAW3.4; a CAW3.5 está em spec-conversa-cliente.spec.ts e a Equipe em spec-equipe.spec.ts).
// Componentes reais, API simulada, dados sintéticos. A largura é simulada pelo matchMedia (jsdom não calcula layout).
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { AguardandoService } from '../atendimento/aguardando.service';
import { Eu, Numero } from '../core/api';
import { EuService } from '../core/eu.service';
import { estabilizar, lerArquivo, texto } from '../test/spec40';
import { ContaPage } from './conta.page';
import {
  PAINEL_DE_OPERACAO,
  PainelDoCliente,
  PainelDoClienteService,
} from './painel-do-cliente.service';
import { PlanoPage } from './plano.page';
import { MEDIA_ESTREITA, ShellDoCliente } from './shell-do-cliente';

@Component({ template: '' })
class Vazio {}

class AguardandoFalso {
  readonly total = signal<number | null>(3);
  readonly temFila = signal(true);
  readonly lista = signal([]);
  readonly acompanhar = vi.fn();
}

const SUPORTE = { whatsapp: '5500000000000', link: 'https://wa.me/5500000000000' };
const RESPONSAVEL: PainelDoCliente = {
  ...PAINEL_DE_OPERACAO,
  modo: 'cliente',
  cliente: { nome: 'Clínica Exemplo', nome_exibicao: null, tem_logo: false },
  responsavel: true,
  menu: ['inicio', 'conversas', 'esperando', 'configurar', 'whatsapp', 'equipe', 'conta'],
  suporte: SUPORTE,
};
const RECEPCAO: PainelDoCliente = {
  ...RESPONSAVEL,
  responsavel: false,
  menu: ['inicio', 'conversas', 'esperando', 'conta'],
};

const NUMERO: Numero = {
  id: 1,
  instancia: 'atend-w3-1',
  apelido: 'WhatsApp da clínica',
  telefone: '5500000000009',
  status: 'conectado',
  status_em: '2026-11-28T10:00:00',
  principal: false,
  ativo: true,
  destino_padrao: null,
  conversas: 0,
};

function eu(nome = 'Ana Exemplo'): Eu {
  return {
    tipo: 'usuario',
    id: 1,
    login: 'ana@example.com',
    nome,
    trocar_senha: false,
    perfil: 'ATENDIMENTO',
    permissoes: {},
  } as unknown as Eu;
}

let original: typeof window.matchMedia | undefined;
function simularLargura(pixels: number): void {
  Object.defineProperty(window, 'matchMedia', {
    configurable: true,
    writable: true,
    value: (media: string) => ({
      // MEDIA_ESTREITA: "(max-width: 44.999rem)", ou seja, até 719 px (1 rem = 16 px)
      matches: pixels <= 44.999 * 16,
      media,
      addEventListener: () => undefined,
      removeEventListener: () => undefined,
    }),
  });
}

function preparar(painel: PainelDoCliente): HttpTestingController {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: '**', component: Vazio }]),
      provideHttpClient(),
      provideHttpClientTesting(),
      { provide: AguardandoService, useClass: AguardandoFalso },
    ],
  });
  TestBed.inject(PainelDoClienteService).painel.set(painel);
  TestBed.inject(EuService).eu.set(eu());
  return TestBed.inject(HttpTestingController);
}

beforeEach(() => (original = window.matchMedia));
afterEach(() => {
  vi.useRealTimers();
  localStorage.clear();
  Object.defineProperty(window, 'matchMedia', {
    configurable: true,
    writable: true,
    value: original,
  });
});

describe('o casco do cliente (CAW3.1, CAW3.2)', () => {
  let fixture: ComponentFixture<ShellDoCliente>;

  async function abrir(
    pixels: number,
    painel: PainelDoCliente,
    numeros: Numero[] = [NUMERO],
  ): Promise<HTMLElement> {
    simularLargura(pixels);
    const http = preparar(painel);
    fixture = TestBed.createComponent(ShellDoCliente);
    fixture.detectChanges();
    for (const r of http.match('/api/conta/cobranca')) r.flush({ estado: null });
    await estabilizar(fixture);
    for (const r of http.match('/api/numeros')) r.flush(numeros);
    await estabilizar(fixture);
    return fixture.nativeElement as HTMLElement;
  }

  afterEach(() => fixture?.destroy());

  it('CAW3.1: em tela larga o topo mostra a situação do WhatsApp (verde e vermelha) e o nome da pessoa', async () => {
    let el = await abrir(1280, RESPONSAVEL);
    const situacao = el.querySelector('[data-whatsapp-situacao]')!;
    expect(texto(situacao)).toContain('WhatsApp conectado');
    expect(situacao.getAttribute('data-situacao')).toBe('conectado');
    expect(texto(el.querySelector('[data-pessoa-nome]'))).toBe('Ana Exemplo');
    fixture.destroy();
    TestBed.resetTestingModule();

    el = await abrir(1280, RESPONSAVEL, [{ ...NUMERO, status: 'desconectado' }]);
    expect(el.querySelector('[data-whatsapp-situacao]')?.getAttribute('data-situacao')).toBe(
      'desconectado',
    );
    expect(texto(el.querySelector('[data-whatsapp-situacao]'))).toContain('desconectado');
  });

  it('CAW3.1: sem número ativo diz que não há WhatsApp conectado; sem Meu WhatsApp no menu (recepção) o topo não mostra a situação', async () => {
    let el = await abrir(1280, RESPONSAVEL, []);
    expect(el.querySelector('[data-whatsapp-situacao]')?.getAttribute('data-situacao')).toBe(
      'nenhum',
    );
    fixture.destroy();
    TestBed.resetTestingModule();

    el = await abrir(1280, RECEPCAO);
    expect(el.querySelector('[data-whatsapp-situacao]')).toBeNull();
    expect(el.querySelector('[data-pessoa]')).not.toBeNull();
  });

  it('CAW3.1: o menu da pessoa tem "Minha conta" (para a tela certa) e "Sair" (apaga a sessão); fecha com Esc', async () => {
    const el = await abrir(1280, RESPONSAVEL);
    expect(el.querySelector('[data-pessoa-menu]')).toBeNull();
    const botao = el.querySelector('[data-pessoa]') as HTMLButtonElement;
    botao.click();
    await estabilizar(fixture);
    expect(botao.getAttribute('aria-expanded')).toBe('true');
    const menu = el.querySelector('[data-pessoa-menu]')!;
    expect(
      Array.from(menu.querySelectorAll('[role="menuitem"]')).map((i) => texto(i)),
    ).toEqual(['Minha conta', 'Sair']);
    expect(menu.querySelector('[data-pessoa-item="conta"]')?.getAttribute('href')).toBe(
      '/cliente/conta',
    );
    el.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    await estabilizar(fixture);
    expect(el.querySelector('[data-pessoa-menu]')).toBeNull();

    botao.click();
    await estabilizar(fixture);
    expect(localStorage.getItem('assistente.token')).toBe('tok');
    (el.querySelector('[data-pessoa-item="sair"]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    expect(localStorage.getItem('assistente.token')).toBeNull();
  });

  it('CAW3.1: só vale o que o servidor manda: sem "conta" no menu, o menu da pessoa tem só "Sair"; na tela estreita o topo não tem o menu da pessoa', async () => {
    let el = await abrir(1280, { ...RECEPCAO, menu: ['inicio'] });
    (el.querySelector('[data-pessoa]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    expect(el.querySelector('[data-pessoa-item="conta"]')).toBeNull();
    expect(el.querySelector('[data-pessoa-item="sair"]')).not.toBeNull();
    // a mesma regra no menu lateral
    expect(el.querySelector('[data-menu="lateral"] [data-item="conta"]')).toBeNull();
    fixture.destroy();
    TestBed.resetTestingModule();

    el = await abrir(360, RESPONSAVEL);
    expect(el.querySelector('[data-topo-direita]')).toBeNull();
    expect(el.querySelector('[data-menu="barra"]')).not.toBeNull();
  });

  it('CAW3.2: o responsável vê os três blocos na ordem e, no pé, "Fale com a gente" (abre fora) e "Sair"', async () => {
    const el = await abrir(1280, RESPONSAVEL);
    const lateral = el.querySelector('[data-menu="lateral"]')!;
    expect(
      Array.from(lateral.querySelectorAll('[data-bloco-titulo]')).map((t) => texto(t)),
    ).toEqual(['Dia a dia', 'Ajustes', 'Conta']);
    const itensDe = (i: number) =>
      Array.from(lateral.querySelectorAll('[role="group"]')[i].querySelectorAll('[data-item]')).map(
        (x) => texto(x),
      );
    expect(itensDe(0)).toEqual(['Início', 'Conversas', 'Esperando você3']);
    expect(itensDe(1)).toEqual(['Configurar a IA', 'Meu WhatsApp', 'Equipe']);
    expect(itensDe(2)).toEqual(['Plano e pagamento', 'Minha conta', 'Ajuda']);
    const pe = lateral.querySelector('[data-pe]')!;
    expect(Array.from(pe.querySelectorAll('[data-item]')).map((x) => texto(x))).toEqual([
      'Fale com a gente',
    ]);
    const suporte = pe.querySelector('[data-item="suporte"]')!;
    expect(suporte.getAttribute('target')).toBe('_blank');
    expect(suporte.querySelector('.pi-external-link')).not.toBeNull();
    // o pé é o último filho do menu
    expect(lateral.lastElementChild).toBe(pe);
  });

  it('CAW3.2: a recepção não vê o bloco Ajustes (bloco sem item não aparece)', async () => {
    const el = await abrir(1280, RECEPCAO);
    const lateral = el.querySelector('[data-menu="lateral"]')!;
    expect(
      Array.from(lateral.querySelectorAll('[data-bloco-titulo]')).map((t) => texto(t)),
    ).toEqual(['Dia a dia', 'Conta']);
    expect(lateral.querySelector('[data-item="equipe"]')).toBeNull();
    expect(lateral.querySelector('[data-item="whatsapp"]')).toBeNull();
    // sem nenhum item de "Dia a dia" no menu do servidor, o bloco some também
    fixture.destroy();
    TestBed.resetTestingModule();
    const so = await abrir(1280, { ...RECEPCAO, menu: ['conta'] });
    expect(
      Array.from(so.querySelectorAll('[data-bloco-titulo]')).map((t) => texto(t)),
    ).toEqual(['Conta']);
  });

  it('tela estreita (item 6): o menu lateral vale a partir de 720 px e a barra de baixo abaixo disso; o CSS do cliente usa o mesmo corte', async () => {
    expect(MEDIA_ESTREITA).toBe('(max-width: 44.999rem)');
    let el = await abrir(720, RESPONSAVEL);
    expect(el.querySelector('[data-menu="lateral"]')).not.toBeNull();
    expect(el.querySelector('[data-menu="barra"]')).toBeNull();
    fixture.destroy();
    TestBed.resetTestingModule();
    el = await abrir(719, RESPONSAVEL);
    expect(el.querySelector('[data-menu="lateral"]')).toBeNull();
    expect(el.querySelector('[data-menu="barra"]')).not.toBeNull();
  });
});

describe('tela estreita (item 6): o CSS do cliente usa o mesmo corte do casco', () => {
  it('cliente.css repete (max-width: 44.999rem) e não sobrou o corte antigo', async () => {
    const css = await lerArquivo('src/app/cliente/cliente.css');
    expect(css).toContain('@media (max-width: 44.999rem)');
    expect(css).not.toContain('63.999rem');
  });
});

describe('Minha conta em seções (CAW3.3)', () => {
  async function abrir(painel: PainelDoCliente, trocarSenha = false) {
    const http = preparar(painel);
    TestBed.inject(EuService).eu.set({ ...eu(), trocar_senha: trocarSenha });
    const fixture = TestBed.createComponent(ContaPage);
    fixture.detectChanges();
    if (trocarSenha) {
      // W1: com a senha provisória nem pede os aceites e a seção Documentos não aparece
      http.expectNone('/api/conta/termos');
      expect(fixture.nativeElement.querySelector('[data-secao="documentos"]')).toBeNull();
    } else {
      http.expectOne('/api/conta/termos').flush([]);
      http.expectOne('/api/conta/aceites').flush([]);
    }
    // Spec D, D2: a ficha cadastral (o responsável a recebe inteira; os outros, só o nome do negócio)
    for (const r of http.match('/api/conta/dados-cadastrais'))
      r.flush(
        painel.responsavel
          ? { versao: 1, atualizado_em: null, dados: {}, completo: false, faltando: [], somente_leitura: false }
          : { versao: 1, atualizado_em: null, dados: { nome_do_negocio: 'Negócio' }, somente_leitura: true },
      );
    for (const outro of http.match(() => true))
      outro.flush({ nome: 'Clínica', nome_exibicao: null, tem_logo: false, tema: 'deu-retorno' });
    await estabilizar(fixture);
    return { http, fixture, el: fixture.nativeElement as HTMLElement };
  }

  it('o responsável vê Seus dados, os dados cadastrais, Seu negócio no painel e Documentos, nessa ordem', async () => {
    const { el, fixture } = await abrir(RESPONSAVEL);
    expect(
      Array.from(el.querySelectorAll('[data-secao] > h2')).map((t) => texto(t)),
    ).toEqual([
      'Seus dados',
      'Dados do negócio',
      'Responsável',
      'Dados de cobrança',
      'Seu negócio no painel',
      'Documentos',
    ]);
    // a seção da clínica traz logo, nome e cores
    const clinica = el.querySelector('[data-secao="clinica"]')!;
    expect(clinica.querySelector('[data-identidade]')).not.toBeNull();
    expect(clinica.querySelector('[data-nome-da-clinica]')).not.toBeNull();
    expect(clinica.querySelector('[data-cores]')).not.toBeNull();
    // o e-mail de acesso fica em Seus dados
    expect(texto(el.querySelector('[data-secao="dados"]'))).toContain(
      'E-mail de acesso: ana@example.com',
    );
    fixture.destroy();
  });

  it('a recepção não vê "Seu negócio no painel": só Seus dados, Dados do negócio e Documentos', async () => {
    const { el, fixture } = await abrir(RECEPCAO);
    expect(
      Array.from(el.querySelectorAll('[data-secao] > h2')).map((t) => texto(t)),
    ).toEqual(['Seus dados', 'Dados do negócio', 'Documentos']);
    expect(el.querySelector('[data-secao="clinica"]')).toBeNull();
    expect(el.querySelector('[data-cores]')).toBeNull();
    fixture.destroy();
  });

  it('"Trocar senha" abre os campos em uma coluna; "Cancelar" fecha; com a senha provisória já vêm abertos', async () => {
    const { el, fixture } = await abrir(RESPONSAVEL);
    expect(el.querySelector('[data-senha]')).toBeNull();
    (el.querySelector('[data-abrir-senha]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    expect(el.querySelector('[data-abrir-senha]')).toBeNull();
    const form = el.querySelector('[data-senha]')!;
    expect(form.classList.contains('otz-grade')).toBe(true);
    expect(form.querySelectorAll('input')).toHaveLength(3);
    (el.querySelector('[data-fechar-senha]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    expect(el.querySelector('[data-senha]')).toBeNull();
    expect(el.querySelector('[data-abrir-senha]')).not.toBeNull();
    fixture.destroy();
    TestBed.resetTestingModule();

    const provisoria = await abrir(RESPONSAVEL, true);
    expect(provisoria.el.querySelector('[data-senha]')).not.toBeNull();
    expect(provisoria.el.querySelector('[data-abrir-senha]')).toBeNull();
    expect(provisoria.el.querySelector('[data-fechar-senha]')).toBeNull();
    provisoria.fixture.destroy();
  });

  it('responsável com senha provisória não vê "Seu negócio no painel" e nenhum pedido de identidade é feito', async () => {
    const { http, el, fixture } = await abrir(RESPONSAVEL, true);
    expect(el.querySelector('[data-secao="clinica"]')).toBeNull();
    expect(el.querySelector('[data-secao="dados"]')).not.toBeNull();
    http.expectNone('/api/cliente/identidade');
    fixture.destroy();
  });

  it('o logo tem envio próprio: a miniatura, o envio e o remover ficam num cartão, e o nome noutro', async () => {
    const { el, fixture } = await abrir(RESPONSAVEL);
    expect(el.querySelector('[data-identidade] [data-form-logo]')).not.toBeNull();
    expect(el.querySelector('[data-identidade] [data-form-identidade]')).toBeNull();
    expect(el.querySelector('[data-nome-da-clinica] [data-form-identidade]')).not.toBeNull();
    fixture.destroy();
  });
});

describe('Plano: o dia do teste no primeiro cartão (CAW3.4)', () => {
  async function abrir(painel: PainelDoCliente, cobranca: object | null) {
    const http = preparar(painel);
    const fixture = TestBed.createComponent(PlanoPage);
    fixture.detectChanges();
    http
      .expectOne('/api/cliente/uso')
      .flush({ mes: '2026-11', respostas_da_ia: 0, franquia: 3000, situacao: 'normal' });
    const req = http.expectOne('/api/conta/cobranca');
    if (cobranca) req.flush(cobranca);
    else req.flush({ detail: 'Not Found' }, { status: 404, statusText: 'Not Found' });
    await estabilizar(fixture);
    return { fixture, el: fixture.nativeElement as HTMLElement };
  }

  const TESTE = {
    estado: 'teste',
    teste_ate: '2026-12-27',
    plano: 'Essencial',
    valor_centavos: 29700,
    proximo_vencimento: '2026-12-28',
    cobranca_ativa: true,
    historico: [],
  };

  function hoje(ano: number, mes: number, dia: number): void {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date(ano, mes - 1, dia, 12));
  }

  it('o responsável vê "Dia 3 de 30 · termina em 27/12", o plano, o valor e a primeira cobrança (data e valor) com a cobrança ativa', async () => {
    hoje(2026, 11, 30);
    const { el, fixture } = await abrir(RESPONSAVEL, TESTE);
    const primeiro = el.querySelector('section.otz-card')!;
    expect(primeiro.hasAttribute('data-teste')).toBe(true);
    expect(texto(el.querySelector('[data-teste-titulo]'))).toBe('Seu teste');
    expect(texto(el.querySelector('[data-teste-ate]'))).toBe('Dia 3 de 30 · termina em 27/12');
    expect(texto(el.querySelector('[data-teste-plano]'))).toBe('Plano Essencial · R$ 297,00 por mês');
    expect(el.querySelector('[data-cobranca-nao-ativada]')).toBeNull();
    expect(texto(el.querySelector('[data-primeira-cobranca]'))).toContain('28/12/2026');
    expect(texto(el.querySelector('[data-primeira-cobranca]'))).toContain('R$');
    expect(texto(el.querySelector('[data-primeira-cobranca]'))).toContain('297,00');
    fixture.destroy();
  });

  it('CAB.7: a assinatura criada na aprovação (teste_ate = hoje + 29) aparece como "Dia 1 de 30"', async () => {
    hoje(2026, 11, 29);
    const { el, fixture } = await abrir(RESPONSAVEL, { ...TESTE, teste_ate: '2026-12-28', proximo_vencimento: '2026-12-29' });
    expect(texto(el.querySelector('[data-teste-ate]'))).toBe('Dia 1 de 30 · termina em 28/12');
    fixture.destroy();
  });

  it('o primeiro e o último dia do teste são o dia 1 e o dia 30', async () => {
    hoje(2026, 11, 28);
    let r = await abrir(RESPONSAVEL, TESTE);
    expect(texto(r.el.querySelector('[data-teste-ate]'))).toBe('Dia 1 de 30 · termina em 27/12');
    r.fixture.destroy();
    TestBed.resetTestingModule();
    hoje(2026, 12, 27);
    r = await abrir(RESPONSAVEL, TESTE);
    expect(texto(r.el.querySelector('[data-teste-ate]'))).toBe('Dia 30 de 30 · termina em 27/12');
    r.fixture.destroy();
  });

  it('quem não é responsável não recebe data nem valor da cobrança: o cartão mostra só o dia e o fim do teste', async () => {
    hoje(2026, 11, 30);
    const { el, fixture } = await abrir(RECEPCAO, { estado: 'teste', teste_ate: '2026-12-27' });
    expect(texto(el.querySelector('[data-teste-ate]'))).toBe('Dia 3 de 30 · termina em 27/12');
    expect(el.querySelector('[data-primeira-cobranca]')).toBeNull();
    expect(el.querySelector('[data-teste-plano]')).toBeNull();
    fixture.destroy();
  });

  it('teste estendido (mais de 30 dias a correr) não inventa "de 30"; sem teste ou sem assinatura, o cartão não existe', async () => {
    hoje(2026, 11, 30);
    let r = await abrir(RESPONSAVEL, { ...TESTE, teste_ate: '2027-02-27' });
    expect(texto(r.el.querySelector('[data-teste-ate]'))).toBe('Termina em 27/02');
    r.fixture.destroy();
    TestBed.resetTestingModule();
    r = await abrir(RESPONSAVEL, { estado: 'ativa', teste_ate: null });
    expect(r.el.querySelector('[data-teste]')).toBeNull();
    r.fixture.destroy();
    TestBed.resetTestingModule();
    r = await abrir(RESPONSAVEL, null);
    expect(r.el.querySelector('[data-teste]')).toBeNull();
    r.fixture.destroy();
  });

  it('"Precisa mudar algo no plano?" tem um link "Fale com a gente" e nenhum botão coral', async () => {
    const { el, fixture } = await abrir(RESPONSAVEL, null);
    const cartao = el.querySelector('[data-fale-com-a-gente]')!;
    expect(texto(cartao.querySelector('h2'))).toBe('Precisa mudar algo no plano?');
    const link = cartao.querySelector('a') as HTMLAnchorElement;
    expect(texto(link)).toBe('Fale com a gente');
    expect(link.getAttribute('href')).toBe(SUPORTE.link);
    expect(cartao.querySelector('.otz-botao')).toBeNull();
    fixture.destroy();
  });
});
