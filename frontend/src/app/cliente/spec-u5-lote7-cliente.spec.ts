// Spec U5, lote 7 (U18 a U21): acabamento do painel do cliente. O ambiente de teste não calcula layout: as medidas saem das regras de CSS lidas do disco e das capturas da
// verificação; o resto usa componentes reais, API simulada e dados sintéticos. As partes de Plano, Minha conta, Equipe e do Início ficam nos specs dessas telas.
import { ApplicationRef, Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { Numero } from '../core/api';
import { AuthService } from '../core/auth.service';
import { estabilizar, lerArquivo, texto } from '../test/spec40';
import { AbaConexao } from '../numeros/numero/aba-conexao';
import { ConfigurarPage } from './configurar.page';
import { AtendimentoDoCliente } from './configurar.service';
import { CresceComOTexto } from './cresce-com-o-texto';
import { PAINEL_DE_OPERACAO, PainelDoCliente, PainelDoClienteService } from './painel-do-cliente.service';
import { SECOES_DA_BASE } from './base-da-ia';
import { erroDoNumero, mascararDigitado } from './mascara-do-telefone';

@Component({ template: '' })
class Vazio {}

const PAINEL: PainelDoCliente = {
  ...PAINEL_DE_OPERACAO,
  modo: 'cliente',
  cliente: { nome: 'Negócio Exemplo', nome_exibicao: null, tem_logo: false },
  responsavel: true,
  menu: ['inicio', 'whatsapp', 'configurar', 'conta'],
  numeros_limite: 3,
};

const NUMERO: Numero = {
  id: 7,
  instancia: 'atend-c2-1',
  apelido: 'Recepção',
  telefone: '5500000000007',
  status: 'conectado',
  status_em: '2026-10-15T10:00:00',
  principal: true,
  ativo: true,
  destino_padrao: null,
  conversas: 0,
};

const CONFIG: AtendimentoDoCliente = {
  como_responde: 'ia_primeiro',
  instrucoes: 'Fale com carinho',
  informacoes: '',
  horario: null,
  fuso: 'America/Sao_Paulo',
  mensagem_ao_passar: 'Já chamo a equipe',
  avisar_sem_resposta_min: 15,
};

let http: HttpTestingController;

function preparar(painel: PainelDoCliente = PAINEL): void {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({ providers: [provideRouter([{ path: '**', component: Vazio }]), provideHttpClient(), provideHttpClientTesting()] });
  http = TestBed.inject(HttpTestingController);
  TestBed.inject(PainelDoClienteService).painel.set(painel);
}

afterEach(() => {
  localStorage.clear();
  vi.unstubAllGlobals();
});

function regra(css: string, seletor: string): string {
  const inicio = css.indexOf(`${seletor} {`);
  expect(inicio, `regra ${seletor}`).toBeGreaterThanOrEqual(0);
  return css.slice(inicio, css.indexOf('}', inicio));
}

describe('CAU5.18: uma largura só para o conteúdo, centralizada ao lado do menu', () => {
  it('CAU5.18.1: o casco define a largura (1.200 px) e a coluna de toda página do router é limitada e centralizada', async () => {
    const css = await lerArquivo('src/app/cliente/shell-do-cliente.css');
    expect(regra(css, '.cliente-conteudo')).toContain('--cliente-largura: 75rem');
    const pagina = regra(css, ':host ::ng-deep .cliente-conteudo > :not(router-outlet):not(.cliente-rodape)');
    expect(pagina).toContain('max-width: var(--cliente-largura)');
    expect(pagina).toContain('margin-inline: auto');
    expect(pagina).toContain('width: 100%');
    // o rodapé segue a mesma coluna
    const rodape = regra(css, '.cliente-rodape');
    expect(rodape).toContain('max-width: var(--cliente-largura)');
    expect(rodape).toContain('margin-inline: auto');
  });

  it('CAU5.18.2: a regra só limita a largura: não mexe em altura, display nem overflow (a conversa de altura cheia segue como é)', async () => {
    const css = await lerArquivo('src/app/cliente/shell-do-cliente.css');
    const pagina = regra(css, ':host ::ng-deep .cliente-conteudo > :not(router-outlet):not(.cliente-rodape)');
    for (const proibido of ['height', 'display', 'overflow', 'flex', 'position']) expect(pagina, proibido).not.toContain(proibido);
  });

  it('CAU5.18.3: nenhuma página nem o cliente.css fixa largura própria do host (as telas sem o cliente.css, como Indicadores, entram na mesma coluna)', async () => {
    const css = await lerArquivo('src/app/cliente/cliente.css');
    expect(css).not.toMatch(/:host(\(\.[a-z-]+\))?\s*\{\s*max-width/);
    for (const arq of ['inicio.page.ts', 'conversas.page.ts', 'indicadores/indicadores-do-cliente.page.ts', 'ia-avancada.page.ts', '../numeros/numero/numero.page.ts']) {
      expect(await lerArquivo(`src/app/cliente/${arq}`), arq).not.toMatch(/(^|\s)max-width:\s*(60|75)rem/);
    }
  });
});

describe('CAU5.19: Configurar a IA', () => {
  async function abrir(config: AtendimentoDoCliente = CONFIG): Promise<{ el: HTMLElement; fixture: ComponentFixture<ConfigurarPage> }> {
    // Primeira configuração (o passo "instrucoes" do Início aberto): a tela é guiada e tem o "Continuar"
    preparar({ ...PAINEL, primeiros_passos: [{ passo: 'instrucoes', feito: false }] });
    const fixture = TestBed.createComponent(ConfigurarPage);
    fixture.detectChanges();
    await estabilizar(fixture, 2);
    http.expectOne('/api/numeros').flush([NUMERO]);
    await estabilizar(fixture, 2);
    http.expectOne('/api/cliente/atendimento/7').flush(config);
    await estabilizar(fixture);
    return { el: fixture.nativeElement as HTMLElement, fixture };
  }

  it('CAU5.19.1: cada opção de "Como a IA responde" é um cartão inteiro clicável, com o título ao lado do círculo e a descrição embaixo', async () => {
    const { el, fixture } = await abrir();
    const opcoes = Array.from(el.querySelectorAll<HTMLElement>('[data-modo]'));
    expect(opcoes).toHaveLength(4);
    for (const o of opcoes) {
      expect(o.tagName).toBe('LABEL');
      expect(o.classList.contains('configurar-opcao')).toBe(true);
      const topo = o.querySelector('.configurar-opcao__topo')!;
      // o círculo e o título no mesmo bloco, a descrição fora dele (embaixo)
      expect(topo.querySelector('input[type="radio"]')).not.toBeNull();
      expect(topo.querySelector('.cliente-linha__nome')).not.toBeNull();
      expect(o.querySelector('.cliente-linha__previa')?.parentElement).toBe(o);
    }
    // as outras listas do painel (conversas, números ignorados) não ganham a classe
    expect(el.querySelectorAll('.configurar-opcao__topo')).toHaveLength(4);
    const fonte = await lerArquivo('src/app/cliente/configurar.page.ts');
    expect(regra(fonte, '.configurar-opcao__topo')).toContain('justify-content: flex-start');
    expect(regra(fonte, '.configurar-opcao')).toContain('cursor: pointer');
    expect(fonte).toContain('.configurar-opcao:has(input:checked)');
    expect(fonte).toContain('.configurar-opcao:has(input:focus-visible)');
    fixture.destroy();
  });

  it('CAU5.19.2: as caixas de "Instruções para a IA" e das seções crescem com o texto, sem rolagem própria', async () => {
    const { el, fixture } = await abrir();
    (el.querySelector('[data-continuar]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    const caixas = Array.from(el.querySelectorAll<HTMLTextAreaElement>('#cfg-instrucoes, [id^="cfg-secao-"]'));
    expect(caixas).toHaveLength(1 + SECOES_DA_BASE.length);
    for (const c of caixas) {
      expect(c.classList.contains('cliente-cresce'), c.id).toBe(true);
      expect(c.hasAttribute('appcrescecomotexto'), c.id).toBe(true);
    }
    const css = await lerArquivo('src/app/cliente/cliente.css');
    const r = regra(css, 'textarea.otz-campo__controle.cliente-cresce');
    expect(r).toContain('field-sizing: content');
    expect(r).toContain('min-height: 7.5rem');
    expect(r).toContain('overflow-y: hidden');
    expect(r).not.toContain('max-height');
    fixture.destroy();
  });

  it('CAU5.19.2: sem field-sizing no navegador, a diretiva reserva a altura do texto e esconde a rolagem da caixa', async () => {
    vi.stubGlobal('CSS', { supports: () => false });
    @Component({ imports: [CresceComOTexto], template: '<textarea appCresceComOTexto></textarea>' })
    class Hospedeiro {}
    TestBed.configureTestingModule({});
    const f = TestBed.createComponent(Hospedeiro);
    f.detectChanges();
    await estabilizar(f);
    const caixa = (f.nativeElement as HTMLElement).querySelector('textarea')!;
    expect(caixa.style.overflowY).toBe('hidden');
    expect(caixa.style.height).toMatch(/px$/);
    f.destroy();
  });

  it('CAU5.19.2: com field-sizing no navegador, a diretiva não mexe na caixa', async () => {
    vi.stubGlobal('CSS', { supports: () => true });
    @Component({ imports: [CresceComOTexto], template: '<textarea appCresceComOTexto></textarea>' })
    class Hospedeiro {}
    TestBed.configureTestingModule({});
    const f = TestBed.createComponent(Hospedeiro);
    f.detectChanges();
    await estabilizar(f);
    const caixa = (f.nativeElement as HTMLElement).querySelector('textarea')!;
    expect(caixa.style.height).toBe('');
    expect(caixa.style.overflowY).toBe('');
    f.destroy();
  });

  it('CAU5.19.3: o exemplo em cinza vem do modelo do segmento da conta; sem ele, o exemplo que já existe', async () => {
    const { el, fixture } = await abrir({ ...CONFIG, exemplos_das_secoes: { servicos: 'Corte de cabelo: R$ 60\nBarba: R$ 40', pagamento: 'Pix e cartão.' } });
    (el.querySelector('[data-continuar]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    const dica = (id: string) => el.querySelector<HTMLTextAreaElement>(`#cfg-secao-${id}`)!.getAttribute('placeholder');
    expect(dica('servicos')).toBe('Corte de cabelo: R$ 60\nBarba: R$ 40');
    expect(dica('pagamento')).toBe('Pix e cartão.');
    // a seção que o modelo não escreve fica com o exemplo de antes
    expect(dica('perguntas')).toBe(SECOES_DA_BASE.find((s) => s.id === 'perguntas')!.exemplo);
    fixture.destroy();
  });

  it('CAU5.19.3: conta sem modelo ({}) ou resposta sem o campo: todos os exemplos de antes', async () => {
    for (const config of [{ ...CONFIG, exemplos_das_secoes: {} }, CONFIG]) {
      const { el, fixture } = await abrir(config);
      (el.querySelector('[data-continuar]') as HTMLButtonElement).click();
      await estabilizar(fixture);
      for (const s of SECOES_DA_BASE) expect(el.querySelector(`#cfg-secao-${s.id}`)?.getAttribute('placeholder'), s.id).toBe(s.exemplo);
      fixture.destroy();
      TestBed.resetTestingModule();
    }
  });
});

describe('CAU5.20.3: máscara dos números (Pediu para não ser atendido e Números ignorados)', () => {
  it('só o número inteiro colado num campo vazio, com 12 ou 13 dígitos e o 55, perde o 55', () => {
    expect(mascararDigitado('5542999990000', '', true)).toBe('(42) 99999-0000');
    expect(mascararDigitado('554299990000', '', true)).toBe('(42) 9999-0000');
    // digitado, a máscara segue o digitado
    expect(mascararDigitado('5542999990000', '', false)).toBe('(55) 42999-9900');
    expect(mascararDigitado('(55) 99999-88889', '(55) 99999-8888', false)).toBe('(55) 99999-8888');
    // colado num campo que já tinha texto
    expect(mascararDigitado('5542999990000', '(4', true)).toBe('(55) 42999-9900');
    // o "+" fica só com os dígitos
    expect(mascararDigitado('+5542999990000', '', true)).toBe('+5542999990000');
  });

  it('colado com mais de 11 dígitos sem + e sem 55 fica como veio e o erro diz o que fazer; o Brasil válido segue sem erro', () => {
    for (const fora of ['351912345678', '00351912345678']) {
      const campo = mascararDigitado(fora, '', true);
      expect(campo).toBe(fora);
      expect(erroDoNumero(campo)).toContain('mais de 11 dígitos');
    }
    expect(erroDoNumero(mascararDigitado('5542999990000', '', true))).toBeNull();
    expect(erroDoNumero('+351912345678')).toBeNull();
  });
});

describe('CAU5.19.2: a diretiva só mede quando o texto muda', () => {
  it('sem field-sizing, uma renderização sem mudança de texto não reescreve a altura; mudando o texto, mede de novo', async () => {
    vi.stubGlobal('CSS', { supports: () => false });
    @Component({ imports: [CresceComOTexto], template: '<textarea appCresceComOTexto></textarea>' })
    class Hospedeiro {}
    TestBed.configureTestingModule({});
    const f = TestBed.createComponent(Hospedeiro);
    f.detectChanges();
    await estabilizar(f);
    const caixa = (f.nativeElement as HTMLElement).querySelector('textarea')!;
    const app = TestBed.inject(ApplicationRef);
    caixa.style.height = '123px';
    app.tick();
    expect(caixa.style.height).toBe('123px');
    caixa.value = 'outra coisa';
    caixa.dispatchEvent(new Event('input'));
    expect(caixa.style.height).not.toBe('123px');
    f.destroy();
  });
});

describe('CAU5.20: Meu WhatsApp e WhatsApp e IA', () => {
  const TERMO = { documento: 'termo-de-risco-da-conexao', titulo: 'Termo', versao: '1', sha256: 'abc', exige_novo_aceite: false };
  const ACEITE = { documento: 'termo-de-risco-da-conexao', versao: '1', aceito_em: '2026-10-15T09:00:00', origem: 'painel' };

  async function abrirAba(
    numeros: Numero[],
    opcoes: { painel?: PainelDoCliente; verComo?: boolean; semAceite?: boolean } = {},
  ): Promise<{ el: HTMLElement; fixture: ComponentFixture<AbaConexao> }> {
    preparar(opcoes.painel ?? PAINEL);
    if (opcoes.verComo) vi.spyOn(TestBed.inject(AuthService), 'emModoAcesso').mockReturnValue(true);
    const fixture = TestBed.createComponent(AbaConexao);
    fixture.detectChanges();
    await estabilizar(fixture, 2);
    http.expectOne('/api/numeros').flush(numeros);
    http.expectOne('/api/conta').flush({ prefixo_conexao: 'atend-c2-' });
    http.expectOne('/api/conta/termos').flush([TERMO]);
    http.expectOne('/api/conta/aceites').flush(opcoes.semAceite ? [] : [ACEITE]);
    if (opcoes.semAceite) http.match((r) => r.url.startsWith('/api/conta/termos/')).forEach((r) => r.flush('# Termo\n\nTexto.'));
    await estabilizar(fixture, 3);
    return { el: fixture.nativeElement as HTMLElement, fixture };
  }

  const principais = (el: HTMLElement): string[] =>
    Array.from(el.querySelectorAll('.otz-botao:not(.otz-botao--secundario):not(.otz-botao--perigo)')).map((b) => texto(b));

  it('CAU5.20.1: com o número fora do ar, o único botão principal é Reconectar (e "Conectar outro número" fica com contorno)', async () => {
    const { el, fixture } = await abrirAba([{ ...NUMERO, status: 'desconectado' }]);
    expect(el.querySelector('[data-conectar-outro-botao]')).not.toBeNull();
    expect(principais(el)).toEqual(['Reconectar']);
    fixture.destroy();
  });

  it('CAU5.20.1: com dois números fora do ar, só o primeiro tem Reconectar principal', async () => {
    const { el, fixture } = await abrirAba([
      { ...NUMERO, status: 'desconectado' },
      { ...NUMERO, id: 8, apelido: 'Financeiro', status: 'desconectado', principal: false },
    ]);
    expect(el.querySelectorAll('[data-reconectar]')).toHaveLength(2);
    expect(principais(el)).toEqual(['Reconectar']);
    fixture.destroy();
  });

  it('CAU5.20.1: o número desativado não ganha o botão principal: o principal é do primeiro número ATIVO fora do ar', async () => {
    const { el, fixture } = await abrirAba([
      { ...NUMERO, id: 6, apelido: 'Antigo', status: 'desconectado', ativo: false },
      { ...NUMERO, id: 8, apelido: 'Financeiro', status: 'desconectado', principal: false },
    ]);
    const principal = Array.from(el.querySelectorAll('.otz-botao:not(.otz-botao--secundario):not(.otz-botao--perigo)'));
    expect(principal).toHaveLength(1);
    expect(principal[0].closest('[data-numero]')?.getAttribute('data-numero')).toBe('8');
    fixture.destroy();
  });

  it('CAU5.20.1: tudo conectado e a IA por configurar: o principal é "Configurar a IA"; sem pendência, "Conectar outro número"', async () => {
    const porConfigurar: PainelDoCliente = { ...PAINEL, primeiros_passos: [{ passo: 'instrucoes', feito: false }] };
    const a = await abrirAba([NUMERO], { painel: porConfigurar });
    expect(principais(a.el)).toEqual(['Configurar a IA']);
    a.fixture.destroy();
    TestBed.resetTestingModule();
    const b = await abrirAba([NUMERO]);
    expect(principais(b.el)).toEqual(['Conectar outro número']);
    b.fixture.destroy();
  });

  it('CAU5.20.1: com o termo por aceitar, o único principal é "Aceitar e continuar"', async () => {
    const { el, fixture } = await abrirAba([{ ...NUMERO, status: 'desconectado' }], { semAceite: true });
    expect(el.querySelector('[data-termo]')).not.toBeNull();
    expect(principais(el)).toEqual(['Aceitar e continuar']);
    fixture.destroy();
  });

  it('CAU5.20.2: o "ver como" ganha, no cartão de cada número, um link (não um botão) para as abas dele; sem "ver como", nenhum', async () => {
    const a = await abrirAba([NUMERO, { ...NUMERO, id: 8, apelido: 'Financeiro', principal: false }], { verComo: true });
    const links = Array.from(a.el.querySelectorAll<HTMLAnchorElement>('[data-abrir-abas]'));
    expect(links.map((l) => l.getAttribute('href'))).toEqual(['/cliente/whatsapp/numero/7', '/cliente/whatsapp/numero/8']);
    for (const l of links) {
      expect(l.classList.contains('otz-botao')).toBe(false);
      expect(l.closest('[data-numero]')).not.toBeNull();
    }
    expect(a.el.querySelector('[data-abas-da-equipe]')).toBeNull();
    a.fixture.destroy();
    TestBed.resetTestingModule();
    const b = await abrirAba([NUMERO]);
    expect(b.el.querySelector('[data-abrir-abas]')).toBeNull();
    b.fixture.destroy();
  });

  it('CAU5.20.2: a frase "A IA responde neste número?" aparece uma vez por número na tela de Meu WhatsApp', async () => {
    const ia = { numero_id: 7, apelido: 'Recepção', responde: true, motivo: null, frase: 'Sim, responde agora.', principal: true, com_servicos: true, conexao: 'conectado' };
    preparar({ ...PAINEL, ia_por_numero: [ia as never] });
    const fixture = TestBed.createComponent(AbaConexao);
    fixture.detectChanges();
    await estabilizar(fixture, 2);
    http.expectOne('/api/numeros').flush([NUMERO]);
    http.expectOne('/api/conta').flush({ prefixo_conexao: 'atend-c2-' });
    http.expectOne('/api/conta/termos').flush([TERMO]);
    http.expectOne('/api/conta/aceites').flush([ACEITE]);
    await estabilizar(fixture, 3);
    expect((fixture.nativeElement as HTMLElement).querySelectorAll('[data-ia-frase]')).toHaveLength(1);
    fixture.destroy();
  });

  it('CAU5.20.4: nenhum estado vazio da área do cliente usa a ilustração; todos usam o ícone do tema', async () => {
    for (const arq of ['numeros/numero/aba-contatos.ts', 'numeros/numero/aba-comandos.ts', 'cliente/bloqueados-do-numero.ts', 'numeros/numeros.page.ts']) {
      const fonte = await lerArquivo(`src/app/${arq}`);
      expect(fonte, arq).not.toContain('empty-state.svg');
      expect(fonte, arq).toContain('otz-estado__icone');
    }
    const css = await lerArquivo('src/styles/otz/otz.css');
    expect(regra(css, '.otz-estado__icone')).toContain('var(--otz-color-text-secondary)');
  });
});

describe('CAU5.21: Indicadores em grade', () => {
  it('CAU5.21.5: os quatro números da página de Indicadores ficam em grade (a página não carrega o cliente.css)', async () => {
    const fonte = await lerArquivo('src/app/cliente/indicadores/indicadores-do-cliente.page.ts');
    expect(fonte).not.toContain('styleUrl');
    const r = regra(fonte, '.cliente-grade');
    expect(r).toContain('display: grid');
    expect(r).toContain('repeat(auto-fit, minmax(10rem, 1fr))');
  });
});
