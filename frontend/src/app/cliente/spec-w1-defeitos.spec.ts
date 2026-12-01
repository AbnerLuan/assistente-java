// Spec W, entrega W1: defeitos e regras de tela do painel do cliente (CAW1.1 a CAW1.13).
// O ambiente de teste não calcula layout (jsdom): as medidas (CAW1.1 a CAW1.3) são conferidas pelas regras do CSS e pela forma dos templates, lidos do disco;
// as medidas reais saem nas capturas da verificação ponta a ponta. Componentes reais, API simulada, dados sintéticos.
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { AguardandoService } from '../atendimento/aguardando.service';
import { EuService } from '../core/eu.service';
import { Eu } from '../core/api';
import { MARCA_NO_TITULO, TituloDaPagina } from '../core/titulo-da-pagina';
import { MarcaService } from '../core/marca.service';
import { TitleStrategy } from '@angular/router';
import { estabilizar, lerArquivo, texto } from '../test/spec40';
import { AjudaService, URL_DA_AJUDA } from './ajuda.service';
import { ContaPage } from './conta.page';
import { PAINEL_DE_OPERACAO, PainelDoCliente, PainelDoClienteService } from './painel-do-cliente.service';
import { PlanoPage } from './plano.page';

@Component({ template: '' })
class Vazio {}

const PAINEL: PainelDoCliente = {
  ...PAINEL_DE_OPERACAO,
  modo: 'cliente',
  cliente: { nome: 'Clínica Exemplo', nome_exibicao: null, tem_logo: false },
  responsavel: true,
  menu: ['inicio', 'conversas', 'esperando', 'conta'],
  suporte: { whatsapp: '5500000000000', link: 'https://wa.me/5500000000000' },
};

const PAGINAS = [
  'ajuda.page.ts',
  'configurar.page.ts',
  'conta.page.ts',
  'conversa.page.ts',
  'conversas.page.ts',
  'equipe.page.ts',
  'esperando.page.ts',
  'identidade-do-cliente.ts',
  'inicio.page.ts',
  'plano.page.ts',
  'shell-do-cliente.ts',
  'whatsapp.page.ts',
];

async function templateDe(arquivo: string): Promise<string> {
  const codigo = await lerArquivo(`src/app/cliente/${arquivo}`);
  return /template:\s*`([\s\S]*?)`,\n\}\)/.exec(codigo)?.[1] ?? '';
}

function preparar(painel: PainelDoCliente = PAINEL): HttpTestingController {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: '**', component: Vazio }]),
      provideHttpClient(),
      provideHttpClientTesting(),
      { provide: AguardandoService, useValue: { total: () => 0, temFila: () => false, lista: () => [], acompanhar: () => undefined } },
    ],
  });
  TestBed.inject(PainelDoClienteService).painel.set(painel);
  return TestBed.inject(HttpTestingController);
}

afterEach(() => localStorage.clear());

describe('CAW1.1 e CAW1.2: botões e campos com medida', () => {
  it('nenhum botão é filho direto de uma grade de campos (otz-grade), em nenhum template do cliente', async () => {
    for (const arq of PAGINAS) {
      const html = await templateDe(arq);
      expect(html.length, arq).toBeGreaterThan(0);
      const doc = new DOMParser().parseFromString(`<body>${html}</body>`, 'text/html');
      const soltos = doc.querySelectorAll(
        '.otz-grade > button, .otz-grade > .otz-botao, .otz-grade > a.otz-botao',
      );
      expect(soltos.length, arq).toBe(0);
    }
  });

  it('o CSS limita o botão (40 px, 120 a 320 px; 48 px e largura cheia só na tela estreita), o campo (420 px) e o conteúdo (uma largura só, 1.200 px, no casco: emenda do U5, lote 7, CAU5.18.1)', async () => {
    const css = await lerArquivo('src/app/cliente/cliente.css');
    expect(css).toMatch(/\.otz-botao:not\(\.otz-botao--icone\)\s*\{[^}]*width: fit-content;[^}]*min-width: 7\.5rem;[^}]*max-width: 20rem;[^}]*min-height: var\(--otz-control-height\);/);
    expect(css).toMatch(/@media \(max-width: 44.999rem\)\s*\{\s*\.otz-botao:not\(\.otz-botao--icone\)\s*\{[^}]*width: 100%;[^}]*var\(--otz-control-height-lg\)/);
    expect(css).toMatch(/input\.otz-campo__controle,\s*select\.otz-campo__controle\s*\{\s*max-width: 26\.25rem;/);
    expect(css).toMatch(/\.otz-grade\s*\{\s*grid-template-columns: minmax\(0, 1fr\);/);
    // U5, lote 7 (U18): saem os 960 px e a classe cliente-larga; a largura única mora no casco (spec-u5-lote7-cliente.spec.ts)
    expect(css).not.toMatch(/:host\s*\{\s*max-width/);
    expect(css).not.toContain('cliente-larga');
  });

  it('nenhuma página escolhe a própria largura: sem a classe cliente-larga (U5, lote 7, CAU5.18.1)', async () => {
    for (const arq of ['inicio.page.ts', 'conversas.page.ts', 'conta.page.ts', 'equipe.page.ts', 'whatsapp.page.ts', 'configurar.page.ts', 'plano.page.ts', 'ajuda.page.ts']) {
      expect(await lerArquivo(`src/app/cliente/${arq}`), arq).not.toContain('cliente-larga');
    }
  });

  it('rádio e caixa de seleção de 20 px', async () => {
    const css = await lerArquivo('src/app/cliente/cliente.css');
    expect(css).toMatch(/input\[type='radio'\],\s*input\[type='checkbox'\]\s*\{[^}]*width: 1\.25rem;[^}]*height: 1\.25rem;/);
    expect(await lerArquivo('src/app/cliente/cores-do-painel.css')).toMatch(/cliente-cor__radio\s*\{[^}]*width: 1\.25rem;/);
  });
});

describe('CAW1.3: nada abaixo de 14 px', () => {
  it('nenhum CSS do cliente usa a legenda de 12 px e as dicas, os números e as etiquetas saem em 14 px', async () => {
    for (const arq of [
      'cliente.css',
      'shell-do-cliente.css',
      'relatorios/relatorio.css',
      'relatorios/relatorios.css',
    ]) {
      const css = await lerArquivo(`src/app/cliente/${arq}`);
      expect(css, arq).not.toMatch(/typography-caption|font-size-xs/);
    }
    const css = await lerArquivo('src/app/cliente/cliente.css');
    expect(css).toMatch(/\.otz-kpi__referencia,\s*\.otz-kpi__rotulo,\s*\.otz-tag--pequena,\s*\.otz-tag\s*\{\s*font: var\(--otz-typography-dense\);/);
    expect(css).toMatch(/\.otz-cabecalho-pagina__subtitulo\s*\{[^}]*font: var\(--otz-typography-body\);/);
  });
});

describe('CAW1.9 e CAW1.13: vocabulário', () => {
  it('nenhum texto do painel do cliente diz "Em breve" nem "pacientes"', async () => {
    for (const arq of [...PAGINAS, 'equipe.service.ts', 'rotulos-do-cliente.ts', 'inicio.service.ts', 'tema.service.ts']) {
      const codigo = await lerArquivo(`src/app/cliente/${arq}`);
      expect(codigo, arq).not.toMatch(/em breve/i);
      expect(codigo, arq).not.toMatch(/pacientes/i);
    }
  });
});

describe('CAW1.6: Ajuda sob /admin', () => {
  it('o pedido é relativo e, sob o base href /admin/, cai em /admin/ajuda/cliente.json', () => {
    const http = preparar();
    TestBed.inject(AjudaService).carregar();
    const pedido = http.expectOne(URL_DA_AJUDA);
    expect(pedido.request.url.startsWith('/')).toBe(false);
    expect(new URL(pedido.request.url, 'https://app.example.com/admin/').pathname).toBe('/admin/ajuda/cliente.json');
    pedido.flush({ topicos: [] });
  });
});

describe('Minha conta (CAW1.5, CAW1.8, CAW1.12)', () => {
  async function abrir(painel: PainelDoCliente = PAINEL, aceites: object[] = [], trocarSenha = false) {
    const http = preparar(painel);
    TestBed.inject(EuService).eu.set({
      tipo: 'usuario', id: 1, login: 'ana@example.com', nome: 'Ana Exemplo', trocar_senha: trocarSenha, perfil: 'ATENDIMENTO', permissoes: {},
    } as unknown as Eu);
    const fixture = TestBed.createComponent(ContaPage);
    fixture.detectChanges();
    if (trocarSenha) {
      http.expectNone('/api/conta/termos');
      http.expectNone('/api/conta/aceites');
    } else {
      http.expectOne('/api/conta/termos').flush([
        { documento: 'termo-de-risco-da-conexao', titulo: 'Termo de conexão do WhatsApp', versao: '1', sha256: 'x', exige_novo_aceite: false },
      ]);
      http.expectOne('/api/conta/aceites').flush(aceites);
    }
    for (const outro of http.match(() => true)) outro.flush({ nome: 'Clínica', nome_exibicao: null, tem_logo: false, tema: 'deu-retorno' });
    await estabilizar(fixture);
    return { http, fixture, el: fixture.nativeElement as HTMLElement };
  }

  it('CAW1.5: sem botão "Sair" e sem o cartão "Precisa de ajuda?"; "E-mail de acesso" no lugar de "Entra com"', async () => {
    const { el, fixture } = await abrir();
    expect(el.querySelector('[data-sair]')).toBeNull();
    expect(el.querySelector('[data-suporte]')).toBeNull();
    expect(texto(el)).not.toContain('Sair');
    expect(texto(el)).not.toContain('Precisa de ajuda?');
    expect(texto(el)).toContain('E-mail de acesso: ana@example.com');
    fixture.destroy();
  });

  it('CAW1.8: com o termo aceito na ativação, lista o documento, a versão e a data, em uma linha, com "Ler"', async () => {
    const { http, el, fixture } = await abrir(PAINEL, [
      { documento: 'termo-de-risco-da-conexao', versao: '1', aceito_em: '2026-11-25T12:00:00Z', origem: 'painel' },
    ]);
    const linha = texto(el.querySelector('[data-documento]'));
    expect(linha).toContain('Termo de conexão do WhatsApp');
    expect(linha).toContain('Versão 1');
    expect(linha).toMatch(/25\/11\/2026/);
    expect(linha).not.toContain('aceito no painel');
    // Spec Z, N1: "Ler o documento" abre a tela pública dos termos na versão aceita, não o markdown cru
    const ler = el.querySelector('[data-ler]') as HTMLAnchorElement;
    expect(ler.getAttribute('href')).toBe('/termos/termo-de-risco-da-conexao/1');
    expect(ler.getAttribute('target')).toBe('_blank');
    expect(el.querySelector('[data-documento-texto]')).toBeNull();
    http.expectNone('/api/conta/termos/termo-de-risco-da-conexao/1');
    expect(texto(el)).not.toContain('O termo aparece aqui');
    fixture.destroy();
  });

  it('CAW1.8: com a senha provisória não pede termos nem aceites e não mostra a seção de documentos', async () => {
    const { el, fixture } = await abrir(PAINEL, [], true);
    expect(el.querySelector('[data-documentos]')).toBeNull();
    fixture.destroy();
  });

  it('CAW1.8: sem aceites, diz que não há documento aceito', async () => {
    const { el, fixture } = await abrir();
    expect(el.querySelector('[data-documento]')).toBeNull();
    expect(texto(el.querySelector('[data-sem-documentos]'))).toContain('Nenhum documento aceito');
    fixture.destroy();
  });

  it('CAW1.12: senha nova curta mostra o erro de tamanho ao sair do campo; cada campo tem o botão de mostrar', async () => {
    const { el, fixture } = await abrir();
    (el.querySelector('[data-abrir-senha]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    const nova = el.querySelector('#conta-nova') as HTMLInputElement;
    nova.value = 'abc';
    nova.dispatchEvent(new Event('input'));
    await estabilizar(fixture);
    expect(el.querySelector('[data-erro-tamanho]')).toBeNull();
    nova.dispatchEvent(new Event('blur'));
    await estabilizar(fixture);
    expect(texto(el.querySelector('[data-erro-tamanho]'))).toContain('pelo menos 10 caracteres');
    for (const campo of ['atual', 'nova', 'confirmacao']) {
      const botao = el.querySelector(`[data-mostrar="${campo}"]`) as HTMLButtonElement;
      expect(botao, campo).not.toBeNull();
      const entrada = el.querySelector(`#conta-${campo === 'confirmacao' ? 'confirmacao' : campo}`) as HTMLInputElement;
      expect(entrada.type).toBe('password');
      botao.click();
      await estabilizar(fixture);
      expect(entrada.type).toBe('text');
    }
    fixture.destroy();
  });
});

describe('Plano (CAW1.9, CAW1.10)', () => {
  async function abrir(respostas: number) {
    const http = preparar();
    const fixture = TestBed.createComponent(PlanoPage);
    fixture.detectChanges();
    http.expectOne('/api/cliente/uso').flush({ mes: '2026-11', respostas_da_ia: respostas, franquia: 3000, situacao: 'normal' });
    http.expectOne('/api/conta/cobranca').flush({ detail: 'Not Found' }, { status: 404, statusText: 'Not Found' });
    await estabilizar(fixture);
    return { fixture, el: fixture.nativeElement as HTMLElement };
  }

  it('com 0 respostas a barra está vazia e "3.000" aparece com ponto', async () => {
    const { el, fixture } = await abrir(0);
    expect((el.querySelector('[data-barra]') as HTMLProgressElement).value).toBe(0);
    expect(texto(el.querySelector('[data-franquia]'))).toContain('3.000');
    expect(texto(el)).not.toMatch(/em breve/i);
    fixture.destroy();
  });

  it('D8: o CSS da barra dá trilho visível e preenchimento coral', async () => {
    const css = await lerArquivo('src/app/cliente/cliente.css');
    expect(css).toMatch(/\.cliente-progresso::-webkit-progress-value\s*\{\s*background-color: var\(--otz-color-action-primary-bg\)/);
    expect(css).toMatch(/\.cliente-progresso::-webkit-progress-bar\s*\{\s*background-color: var\(--otz-color-border-divider\)/);
  });
});

describe('D12: título da aba', () => {
  async function titulo(perfil: 'ATENDIMENTO' | 'PESSOAL' | null): Promise<string> {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([{ path: 'inicio', title: 'Início', component: Vazio }]),
        { provide: TitleStrategy, useExisting: TituloDaPagina },
      ],
    });
    if (perfil) TestBed.inject(EuService).eu.set({ tipo: 'usuario', id: 1, login: 'a', nome: 'A', trocar_senha: false, perfil, permissoes: {} } as unknown as Eu);
    await TestBed.inject(Router).navigateByUrl('/inicio');
    return document.title;
  }

  it('no ATENDIMENTO o título leva a marca; no PESSOAL e sem login fica só o nome da tela', async () => {
    expect(await titulo('ATENDIMENTO')).toBe(`Início · ${MARCA_NO_TITULO}`);
    TestBed.resetTestingModule();
    expect(await titulo('PESSOAL')).toBe('Início');
    TestBed.resetTestingModule();
    expect(await titulo(null)).toBe('Início');
  });

  it('o perfil que chega depois da navegação (config da conta, antes do login) refaz o título com a marca', async () => {
    expect(await titulo(null)).toBe('Início');
    TestBed.inject(MarcaService).perfil.set('ATENDIMENTO');
    TestBed.tick();
    expect(document.title).toBe(`Início · ${MARCA_NO_TITULO}`);
  });
});

describe('D13: rodapé', () => {
  it('fica no fim da área de conteúdo (margem automática em cima)', async () => {
    expect(await lerArquivo('src/app/cliente/shell-do-cliente.css')).toMatch(/\.cliente-rodape\s*\{\s*margin: auto /);
  });
});
