// Spec U5 (lote 8), U25 a U27: Clientes (botões, selos, filtros), abas e ficha, Planos e preços, Auditoria em frases, datas da IA, título de Conversas, gráfico e prévia da régua. API simulada; dados sintéticos.
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { acaoDaAuditoria } from '../auditoria/auditoria.service';
import { ClienteDoSuporte } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { lerArquivo } from '../test/spec40';
import { AbasDaFicha } from './abas-da-ficha';
import { AvisoDoAcesso } from './operacao-na-ficha/aviso-do-acesso';
import { ClientesPage } from './clientes.page';
import { PlanoDaEquipe } from './cobranca.service';
import { PlanosPage } from './planos.page';
import { PreviaDaReguaPage } from './previa-da-regua.page';

@Component({ template: '' })
class Vazio {}

let http: HttpTestingController;
const q = <T extends Element>(f: ComponentFixture<unknown>, s: string) => (f.nativeElement as HTMLElement).querySelector<T>(s);
const texto = (e: Element | null) => (e?.textContent ?? '').replace(/\s+/g, ' ').trim();

function preparar(): void {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [provideRouter([{ path: '**', component: Vazio }]), provideHttpClient(withInterceptors([authInterceptor])), provideHttpClientTesting()],
  });
  http = TestBed.inject(HttpTestingController);
}

afterEach(() => {
  // Spec U14: a lista de Clientes pede também a contagem de bases em bloco único; estas specs não a exercitam
  http?.match((r) => r.url.endsWith('/bases-em-bloco-unico'));
  http?.verify();
  localStorage.clear();
  TestBed.resetTestingModule();
});

const CLIENTE: ClienteDoSuporte = {
  id: 2,
  nome: 'Clínica Sintética B',
  situacao: 'ativo',
  assinatura: 'sem_assinatura',
  numeros_total: 0,
  numeros_conectados: 0,
  numero_pior_status: null,
  numero_pior_status_em: null,
  ultima_recebida_em: null,
  falhas_24h: 0,
  esperando_agora: 0,
  custo_ia_mes_usd: 0,
  limite_custo_ia_usd: 20,
  custo_ia_percentual: 0,
  inicio_do_teste: null,
  dia_do_teste: null,
  minutos_de_suporte_mes: 0,
  calculado_em: null,
  atualizado_ha_s: 30,
  erro_em: null,
  atencao: [],
  dados_faltando: ['cep'],
};

describe('CAU5.25.1: Clientes', () => {
  it('"Registrar aceite" com contorno da marca, "Situação" junto de Buscar e Ordenar e "Sem assinatura" em alerta', async () => {
    preparar();
    const f = TestBed.createComponent(ClientesPage);
    f.detectChanges();
    http.expectOne((r) => r.url === '/api/equipe/suporte/clientes').flush([CLIENTE]);
    await f.whenStable();
    f.detectChanges();
    expect(q(f, '[data-registrar-aceite]')!.classList.contains('clientes__aceite')).toBe(true);
    expect(q(f, '[data-registrar-aceite]')!.classList.contains('otz-botao--secundario')).toBe(false);
    expect(q(f, '[data-novo-cliente]')!.className).toBe('otz-botao');
    const filtros = q(f, '.clientes__filtros')!;
    expect(filtros.querySelector('#clientes-situacao')).not.toBeNull();
    expect(filtros.querySelector('[data-busca]')).not.toBeNull();
    expect(filtros.querySelector('[data-ordem]')).not.toBeNull();
    const alerta = q(f, '[data-tabela] [data-sem-assinatura]')!;
    expect(alerta.classList.contains('otz-tag--erro')).toBe(true);
    expect(texto(alerta)).toBe('Sem assinatura');
    const ts = await lerArquivo('src/app/equipe/clientes.page.ts');
    expect(ts).toMatch(/\.clientes__selos \{[^}]*flex-wrap:\s*nowrap/);
    expect(ts).toMatch(/\.clientes__acoes \{[^}]*flex-wrap:\s*nowrap/);
  });
});

describe('CAU5.26.1: abas da ficha', () => {
  it('a aba aberta fica com aria-current="page" e só ela', async () => {
    preparar();
    await TestBed.inject(Router).navigateByUrl('/equipe/clientes/7/indicadores');
    const f = TestBed.createComponent(AbasDaFicha);
    f.componentRef.setInput('clienteId', 7);
    f.detectChanges();
    await f.whenStable();
    f.detectChanges();
    const marcadas = Array.from((f.nativeElement as HTMLElement).querySelectorAll('[aria-current="page"]'));
    expect(marcadas.map((a) => a.getAttribute('data-aba'))).toEqual(['indicadores']);
    expect(q(f, 'nav')!.classList.contains('otz-abas')).toBe(true);
    expect((f.nativeElement as HTMLElement).querySelectorAll('.otz-abas__aba').length).toBe(7);
  });
});

describe('CAU5.26.2 e CAU5.26.3: um título por tela e um formato de aviso', () => {
  it('Visão geral não repete o título na ficha e a lista de envios não repete o h1 da aba', async () => {
    const indicadores = await lerArquivo('src/app/atendimento/indicadores/indicadores.page.ts');
    expect(indicadores).toMatch(/@if \(!ficha\) \{[^}]*<h1 class="otz-cabecalho-pagina__titulo">Visão geral<\/h1>/s);
    expect(indicadores).not.toContain('<h2 class="otz-cabecalho-pagina__titulo">Visão geral</h2>');
    const lista = await lerArquivo('src/app/atendimento/envios/envios-lista.page.ts');
    expect(lista).toMatch(/@if \(!contexto\?\.semTituloNaLista\)[^}]*<h1[^>]*>Envio em massa<\/h1>/s);
    const ficha = await lerArquivo('src/app/equipe/envio-em-massa/envio-em-massa-do-cliente.ts');
    expect(ficha).toContain('semTituloNaLista: true');
  });

  it('o aviso das abas só de leitura é o mesmo cartão da faixa que edita (data-acesso, data-texto-acesso)', () => {
    preparar();
    const f = TestBed.createComponent(AvisoDoAcesso);
    f.componentRef.setInput('acesso', { erro: () => null, encerrado: () => false, modo: () => 'ver' });
    f.detectChanges();
    const cartao = q(f, '[data-acesso]')!;
    expect(cartao.classList.contains('otz-card')).toBe(true);
    expect(cartao.getAttribute('data-modo')).toBe('ver');
    expect(texto(q(f, '[data-texto-acesso]'))).toContain('só para leitura');
  });
});

describe('CAU5.26.4: ficha do cliente', () => {
  it('Situação em etiqueta, rótulos sem quebra e "Respostas do cadastro" só no cabeçalho', async () => {
    const ts = await lerArquivo('src/app/equipe/ficha-cliente.page.ts');
    expect(ts).toContain('data-situacao');
    expect(ts).toContain('[comLinkDasRespostas]="false"');
    expect(ts).toMatch(/\.ficha__dl dt \{[^}]*white-space:\s*nowrap/);
    expect((ts.match(/data-respostas-do-cadastro/g) ?? []).length).toBe(1);
  });
});

const PLANO: PlanoDaEquipe = {
  codigo: 'estetica-essencial',
  nome: 'Essencial',
  ativo: true,
  vigentes: { mensal: 29700, anual: 267300 },
  precos: [
    { id: 1, periodicidade: 'mensal', valor_centavos: 29700, vigente_desde: '2026-11-01', aplicacao: 'novas', dias_para_existentes: null, motivo: 'preço de teste', criado_por: 'Ju' },
    { id: 2, periodicidade: 'anual', valor_centavos: 267300, vigente_desde: '2026-11-15', aplicacao: 'todas_em_dias', dias_para_existentes: 30, motivo: 'anual', criado_por: null },
  ],
} as unknown as PlanoDaEquipe;

describe('CAU5.27.1: Planos e preços', () => {
  it('histórico em tabela, "Preço novo" atrás de botão, "Desligar o plano" no fim e identificador fora do título', () => {
    preparar();
    const f = TestBed.createComponent(PlanosPage);
    http.expectOne('/api/equipe/planos').flush([PLANO]);
    f.detectChanges();
    expect(texto(q(f, 'h2'))).toBe('Essencial');
    expect(texto(q(f, '[data-codigo]'))).toBe('estetica-essencial');
    const linhas = Array.from((f.nativeElement as HTMLElement).querySelectorAll('[data-historico] [data-versao]')).map((l) => Array.from(l.querySelectorAll('td')).map((c) => texto(c)));
    expect(linhas[0].slice(0, 4)).toEqual(['mensal', 'R$ 297,00', '01/11/2026', 'Só as assinaturas novas']);
    expect(linhas[1][3]).toBe('Todas, daqui a 30 dias');
    expect(q(f, '[data-preco-novo]')).toBeNull();
    q<HTMLButtonElement>(f, '[data-abrir-preco-novo]')!.click();
    f.detectChanges();
    expect(q(f, '[data-preco-novo]')).not.toBeNull();
    expect(q<HTMLButtonElement>(f, '[data-abrir-preco-novo]')!.getAttribute('aria-expanded')).toBe('true');
    const secao = q(f, '[data-plano]')!;
    const botoes = Array.from(secao.querySelectorAll('button'));
    expect(botoes[botoes.length - 1].hasAttribute('data-ligar')).toBe(true);
    q<HTMLButtonElement>(f, '[data-ligar]')!.click();
    http.expectOne('/api/equipe/planos/estetica-essencial/assinaturas').flush([]);
    f.detectChanges();
    expect(q(f, '[data-confirmacao]')).not.toBeNull();
  });
});

describe('CAU5.27.2: Auditoria em frases', () => {
  const nomes = (id: number) => (id === 12 ? 'Clínica Sintética A' : null);
  it('frase com o nome do cliente e o que mudou; sem o nome, o número; a rota continua nos detalhes técnicos', () => {
    const linha = { metodo: 'PUT' as const, rota: '/api/equipe/clientes/{id}/acessos/{funcao}', alvo: { id: 12, funcao: 'numeros_whatsapp' } };
    expect(acaoDaAuditoria(linha, nomes)).toBe('Mudou o acesso de Clínica Sintética A: Números de WhatsApp');
    expect(acaoDaAuditoria({ ...linha, alvo: { id: 99, funcao: 'envio_em_massa' } }, nomes)).toBe('Mudou o acesso de cliente nº 99: Envio em massa');
    expect(acaoDaAuditoria({ metodo: 'POST', rota: '/api/equipe/clientes/{id}/aceites', alvo: { id: 12 } }, nomes)).toBe('Registrou um aceite de Clínica Sintética A');
    expect(acaoDaAuditoria({ metodo: 'POST', rota: '/api/equipe/membros' })).toBe('Criou um membro da equipe');
    expect(acaoDaAuditoria({ metodo: 'GET', rota: '/api/desconhecida' })).toBe('GET /api/desconhecida');
  });
});

describe('CAU5.27.3 a CAU5.27.7: datas, abas, título, gráfico e prévia', () => {
  it('Configurações da IA usa dataHoraSp (fuso de Brasília) nas datas', async () => {
    const ts = await lerArquivo('src/app/equipe/configuracoes-da-ia.page.ts');
    expect(ts).toContain('protected readonly data = dataHoraSp;');
    expect(ts).not.toMatch(/\{\{ [a-z.]+\.(publicado_em|atualizado_em) \}\}/);
    expect((ts.match(/\{\{ data\(/g) ?? []).length).toBe(6);
  });

  it('as abas não ganham barra vertical (overflow-y escondido em .otz-abas)', async () => {
    const css = await lerArquivo('src/styles/otz/otz.css');
    expect(css).toMatch(/\.otz-abas \{[^}]*overflow-x:\s*auto;[^}]*overflow-y:\s*hidden/s);
  });

  it('"Conversas (técnico)" é o título no ATENDIMENTO e "Conversas" no PESSOAL', async () => {
    const ts = await lerArquivo('src/app/conversas/conversas-lista.page.ts');
    expect(ts).toContain("'Conversas (técnico)' : 'Conversas'");
    expect(ts).toContain('{{ titulo() }}');
  });

  it('as séries do gráfico: IA fora do vermelho de erro e sem resposta fora do verde de sucesso, nos temas da marca', async () => {
    for (const arq of ['deu-retorno', 'deu-retorno-escuro']) {
      const css = await lerArquivo(`src/styles/temas/${arq}.css`);
      const serie = (n: number) => css.split(`--otz-color-chart-${n}:`)[1].split(';')[0];
      expect(serie(1), arq).not.toMatch(/coral|erro/);
      expect(serie(3), arq).not.toMatch(/sucesso|3fc08f/);
    }
  });

  it('a prévia da régua põe a explicação embaixo do título (no mesmo bloco)', () => {
    preparar();
    const f = TestBed.createComponent(PreviaDaReguaPage);
    http.expectOne((r) => r.url.startsWith('/api/equipe/cobranca/previa')).flush([]);
    f.detectChanges();
    const bloco = q(f, 'header > div')!;
    expect(bloco.querySelector('h1')).not.toBeNull();
    expect(bloco.querySelector('p.otz-cabecalho-pagina__subtitulo')).not.toBeNull();
  });
});
