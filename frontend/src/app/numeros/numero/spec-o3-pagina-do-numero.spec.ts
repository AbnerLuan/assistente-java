// Spec O, O3 (CAO3.1, CAO3.2 no front): uma página do número montada pelas abas que o perfil pode ver. O cliente (Meu WhatsApp) vê só a aba Conexão; a equipe, na ficha › WhatsApp e IA
// (o "ver como"), vê todas as abas, com desconectar, excluir, ativar e a lista "IA não responde" completa. A aba Conexão é UM componente nos dois lados, e a lista "IA não responde" tem os dois
// tipos ("Não é cliente" e "Pediu para não ser atendido") iguais nos dois lados. Componentes reais, API simulada, dados sintéticos.
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, Routes, provideRouter } from '@angular/router';
import { routes } from '../../app.routes';
import { AuthService } from '../../core/auth.service';
import { Bloqueio, ContatoIgnorado, Eu, Numero } from '../../core/api';
import { EuService } from '../../core/eu.service';
import { NumerosIgnorados } from '../../cliente/numeros-ignorados';
import { PAINEL_DE_OPERACAO, PainelDoCliente, PainelDoClienteService } from '../../cliente/painel-do-cliente.service';
import { WhatsappPage } from '../../cliente/whatsapp.page';
import { soNoVerComoGuard } from '../../cliente/so-no-ver-como.guard';
import { estabilizar, lerArquivo, texto } from '../../test/spec40';
import { ROTAS_NUMERO, OutraTela, abrirPagina, cfg, configurarPagina, num, q, qa } from '../../test/pagina-numero';
import { NumeroPage } from './numero.page';
import { RAIZ_DO_NUMERO } from './numero-contexto';
import { ABAS_DO_NUMERO } from './rotas-do-numero';

const TODAS_AS_ABAS = ['resumo', 'conexao', 'quem-responde', 'limites', 'horario', 'equipe', 'contatos', 'comandos'];

@Component({ template: '' })
class VazioO3 {}

const NUMERO: Numero = {
  id: 7,
  instancia: 'atend-c2-1',
  apelido: 'WhatsApp do negócio',
  telefone: '5500000000007',
  status: 'conectado',
  status_em: '2026-10-15T10:00:00',
  principal: false,
  ativo: true,
  destino_padrao: null,
  conversas: 0,
};

const TERMO_EM_DIA = { documento: 'termo-de-risco-da-conexao', titulo: 'Termo', versao: '1', sha256: 'abc', exige_novo_aceite: false };
const ACEITE = { documento: 'termo-de-risco-da-conexao', versao: '1', aceito_em: '2026-10-15T09:00:00', origem: 'painel' };

const PAINEL: PainelDoCliente = {
  ...PAINEL_DE_OPERACAO,
  modo: 'cliente',
  cliente: { nome: 'Negócio Exemplo', nome_exibicao: null, tem_logo: false },
  responsavel: true,
  menu: ['inicio', 'whatsapp', 'conta'],
};

let http: HttpTestingController;

function prepararCliente(emAcesso = false): void {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({ providers: [provideRouter([{ path: '**', component: VazioO3 }]), provideHttpClient(), provideHttpClientTesting()] });
  http = TestBed.inject(HttpTestingController);
  TestBed.inject(PainelDoClienteService).painel.set(PAINEL);
  if (emAcesso) vi.spyOn(TestBed.inject(AuthService), 'emModoAcesso').mockReturnValue(true);
}

async function abrirMeuWhatsapp(numeros: Numero[] = [NUMERO]): Promise<{ el: HTMLElement; fixture: ComponentFixture<WhatsappPage> }> {
  const fixture = TestBed.createComponent(WhatsappPage);
  fixture.detectChanges();
  await estabilizar(fixture, 2);
  http.expectOne('/api/numeros').flush(numeros);
  http.expectOne('/api/conta').flush({ prefixo_conexao: 'atend-c2-' });
  http.expectOne('/api/conta/termos').flush([TERMO_EM_DIA]);
  http.expectOne('/api/conta/aceites').flush([ACEITE]);
  await estabilizar(fixture, 3);
  return { el: fixture.nativeElement as HTMLElement, fixture };
}

afterEach(() => localStorage.clear());

describe('CAO3.1 o cliente vê só a aba Conexão (Meu WhatsApp)', () => {
  it('Meu WhatsApp é o componente da aba Conexão: estado, reconectar e nenhuma ação que mexe no número', async () => {
    prepararCliente();
    const { el, fixture } = await abrirMeuWhatsapp([{ ...NUMERO, status: 'desconectado' }]);
    expect(el.querySelector('app-aba-conexao')).not.toBeNull();
    expect(texto(el.querySelector('[data-estado]'))).toBe('Desconectado');
    expect(el.querySelector('[data-reconectar]')).not.toBeNull();
    // sem abas, sem glossário, sem desconectar, excluir nem ativar/desativar (CAO3.2 na tela; o servidor também recusa: 403)
    expect(el.querySelector('[role="tablist"]')).toBeNull();
    expect(el.querySelector('[data-glossario]')).toBeNull();
    for (const acao of ['desconectar', 'excluir', 'ativo']) expect(el.querySelector(`[data-acao="${acao}"]`), acao).toBeNull();
    expect(el.querySelector('[data-abas-da-equipe]')).toBeNull();
    fixture.destroy();
  });

  it('o cliente conectado não tem botão de reconectar, só o estado', async () => {
    prepararCliente();
    const { el, fixture } = await abrirMeuWhatsapp();
    expect(texto(el.querySelector('[data-estado]'))).toBe('Conectado');
    expect(el.querySelector('[data-reconectar]')).toBeNull();
    expect(texto(el.querySelector('[data-telefone]'))).toBe('(00) 00000-0007');
    fixture.destroy();
  });

  it('a duplicação acabou: a página do cliente só hospeda a aba Conexão, sem lógica de conexão própria', async () => {
    const pagina = await lerArquivo('src/app/cliente/whatsapp.page.ts');
    expect(pagina).toContain('<app-aba-conexao />');
    for (const proprio of ['conectarNovo', 'reconectar(', 'conferirOTermo', 'qr-tela-cheia', 'forkJoin']) expect(pagina, proprio).not.toContain(proprio);
    const aba = await lerArquivo('src/app/numeros/numero/aba-conexao.ts');
    for (const dela of ['conectarNovo', 'conferirOTermo', 'app-qr-tela-cheia', 'data-proximo-passo', 'data-acao="desconectar"']) expect(aba, dela).toContain(dela);
  });
});

describe('CAO3.1 a equipe, na ficha, vê todas as abas', () => {
  it('no "ver como" o Meu WhatsApp oferece a página completa do número; fora dele, não', async () => {
    prepararCliente(true);
    const { el, fixture } = await abrirMeuWhatsapp();
    const atalho = el.querySelector<HTMLAnchorElement>('[data-abrir-abas]');
    expect(atalho?.getAttribute('href')).toBe('/cliente/whatsapp/numero/7');
    // Spec X lote 3 (CAX13.4)
    expect((atalho?.textContent ?? '').trim()).toBe('Ver detalhes do número');
    fixture.destroy();
    TestBed.resetTestingModule();
    prepararCliente(false);
    const sem = await abrirMeuWhatsapp();
    expect(sem.el.querySelector('[data-abrir-abas]')).toBeNull();
    sem.fixture.destroy();
  });

  it('a rota da página completa só abre no "ver como", com a raiz do painel do cliente, e usa as mesmas abas de Números', () => {
    const cliente = routes.find((r) => r.path === 'cliente')!;
    const whatsapp = cliente.children!.find((r) => r.path === 'whatsapp')!;
    const pagina = whatsapp.children!.find((r) => r.path === 'numero/:numeroId')!;
    expect(pagina.canActivate).toContain(soNoVerComoGuard);
    expect(pagina.children).toBe(ABAS_DO_NUMERO);
    expect((pagina.providers as { provide: unknown; useValue: unknown }[]).find((p) => p.provide === RAIZ_DO_NUMERO)?.useValue).toBe('/cliente/whatsapp/numero');
    const numeros = routes.flatMap((r) => r.children ?? []).find((r) => r.path === 'numeros')!;
    expect(numeros.children!.find((r) => r.path === ':numeroId')!.children).toBe(ABAS_DO_NUMERO);
    expect(ABAS_DO_NUMERO.map((a) => a.path || 'resumo')).toEqual(TODAS_AS_ABAS);
  });

  it('a ficha do cliente abre o "WhatsApp e IA" pelo "ver como"', async () => {
    const fonte = await lerArquivo('src/app/equipe/ficha-cliente.page.ts');
    expect(fonte).toContain('data-bloco="whatsapp-e-ia"');
    expect(fonte).toContain("verComo.abrir(clienteId, 'whatsapp')");
    expect(await lerArquivo('src/app/acesso/acesso.page.ts')).toContain("['whatsapp', '/cliente/whatsapp']");
  });
});

describe('CAO3.1 a página do número na ficha do cliente (raiz do painel do cliente)', () => {
  const RAIZ = '/cliente/whatsapp/numero';
  const ROTAS: Routes = [
    {
      path: 'cliente/whatsapp/numero/:numeroId',
      component: NumeroPage,
      providers: [{ provide: RAIZ_DO_NUMERO, useValue: RAIZ }],
      children: ROTAS_NUMERO[0].children,
    },
    { path: 'cliente/whatsapp', component: OutraTela },
    { path: '**', component: OutraTela },
  ];

  it('mostra todas as abas, navega pela raiz do cliente e não leva às telas da equipe', async () => {
    const { http: h } = configurarPagina(ROTAS);
    const pagina = await abrirPagina(h, `${RAIZ}/5`, { numeros: [num(5, 'Loja Centro')] });
    // número de atendimento: todas menos Comandos, que é do número de comandos (o papel do número escolhe)
    expect(qa(pagina, '[role="tab"]').map((a) => a.getAttribute('data-aba'))).toEqual(TODAS_AS_ABAS.filter((a) => a !== 'comandos'));
    expect(q(pagina, '.numero__atalhos')).toBeNull();
    expect(q(pagina, 'a[href="/cliente/whatsapp"]')).not.toBeNull();
    q<HTMLButtonElement>(pagina, '#numero-aba-limites')!.click();
    await estabilizar(null, 4);
    expect(TestBed.inject(Router).url).toBe(`${RAIZ}/5/limites`);
    expect(q(pagina, '#numero-aba-limites')!.getAttribute('aria-selected')).toBe('true');
  });

  it('CAU5.15.6 o nome da conexão (atend-...) não aparece no "ver como": fica na operação dos números da equipe', async () => {
    const { http: h } = configurarPagina(ROTAS);
    const pagina = await abrirPagina(h, `${RAIZ}/5/conexao`, { numeros: [num(5, 'Loja Centro', { telefone: '5585984662609' })] });
    expect(texto(q(pagina, '.aba__nota'))).toContain('(85) 98466-2609');
    expect(texto(q(pagina, '.aba__nota'))).not.toContain('atend-loja-centro');
  });

  it('o número de comandos troca Limites, Horário e Equipe por Comandos: as abas valem pelo papel do número', async () => {
    const { http: h } = configurarPagina(ROTAS);
    const pagina = await abrirPagina(h, `${RAIZ}/5`, { numeros: [num(5, 'Loja Centro')], configs: { 5: cfg({ numero_id: 5, papel: 'comandos' }) } });
    expect(qa(pagina, '[role="tab"]').map((a) => a.getAttribute('data-aba'))).toEqual(['resumo', 'conexao', 'quem-responde', 'contatos', 'comandos']);
  });

  it('a aba Conexão da equipe tem as ações que só ela faz, com confirmação', async () => {
    const { http: h, confirmacao } = configurarPagina(ROTAS);
    const pagina = await abrirPagina(h, `${RAIZ}/5/conexao`, { numeros: [num(5, 'Loja Centro')] });
    expect(qa(pagina, '[data-acao]').map((b) => b.getAttribute('data-acao'))).toEqual(['desconectar', 'ativo', 'excluir']);
    expect(q(pagina, '[data-glossario]')).not.toBeNull();
    q<HTMLButtonElement>(pagina, '[data-acao="desconectar"]')!.click();
    await estabilizar(null, 2);
    expect(confirmacao.perguntas[0].titulo).toBe('Desconectar número');
    h.expectNone((r) => r.method === 'POST' && r.url.endsWith('/desconectar'));
  });

  it('excluir o número no "ver como" volta para o Meu WhatsApp do cliente, não para a lista da equipe', async () => {
    const { http: h, confirmacao } = configurarPagina(ROTAS);
    const pagina = await abrirPagina(h, `${RAIZ}/5/conexao`, { numeros: [num(5, 'Loja Centro')] });
    q<HTMLButtonElement>(pagina, '[data-acao="excluir"]')!.click();
    await estabilizar(null, 2);
    confirmacao.responder(true);
    await estabilizar(null, 2);
    h.expectOne((r) => r.method === 'DELETE' && r.url === '/api/numeros/5').flush({ ok: true });
    await estabilizar(null, 4);
    expect(TestBed.inject(Router).url).toBe('/cliente/whatsapp');
  });

  it('o usuário só com Números enxerga a aba Conexão e mais nada além do Resumo (o servidor recusa o resto: 403)', async () => {
    const { http: h } = configurarPagina(ROTAS);
    TestBed.inject(EuService).eu.set({ tipo: 'usuario', id: 9, login: 'g', nome: 'G', trocar_senha: false, permissoes: { numeros: 'editar' } } as unknown as Eu);
    const pagina = await abrirPagina(h, `${RAIZ}/5`, { numeros: [num(5, 'Loja Centro')] });
    expect(qa(pagina, '[role="tab"]').map((a) => a.getAttribute('data-aba'))).toEqual(['resumo', 'conexao']);
  });
});

describe('IA não responde: os dois tipos, iguais no cliente e na equipe', () => {
  const IGNORADOS: ContatoIgnorado[] = [{ numero_id: 3, contato: '5542999998888', apelido: 'Colega', criado_em: '2026-10-15T13:00:00' }];
  const BLOQUEADOS: Bloqueio[] = [{ numero_id: 3, jid: '5542999990001@s.whatsapp.net', motivo: 'pediu para parar', criado_em: '2026-10-15T10:00:00' }];

  async function abrir(equipe: boolean) {
    localStorage.clear();
    localStorage.setItem('assistente.token', 'tok');
    localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
    TestBed.configureTestingModule({ providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    TestBed.inject(EuService).eu.set({
      tipo: 'usuario',
      id: 9,
      login: 'g',
      nome: 'G',
      trocar_senha: false,
      permissoes: { atendimento_bloqueios: 'editar' },
    } as unknown as Eu);
    const fixture = TestBed.createComponent(NumerosIgnorados);
    fixture.componentRef.setInput('numeroId', 3);
    fixture.componentRef.setInput('equipe', equipe);
    await estabilizar(fixture);
    http.expectOne('/api/atendimento/numeros/3/ignorados').flush(IGNORADOS);
    http.expectOne('/api/atendimento/numeros/3/bloqueios').flush(BLOQUEADOS);
    await estabilizar(fixture);
    return { el: fixture.nativeElement as HTMLElement, fixture };
  }

  it('o cliente mexe no "Não é cliente" e só vê o "Pediu para não ser atendido"', async () => {
    const { el, fixture } = await abrir(false);
    expect(texto(el.querySelector('#ignorados-titulo'))).toBe('Não é cliente');
    expect(texto(el.querySelector('#titulo-bloqueios'))).toBe('Pediu para não ser atendido');
    expect(el.querySelector('[data-remover]')).not.toBeNull();
    expect(el.querySelector('[data-ignorados-form]')).not.toBeNull();
    expect(texto(el.querySelector('[data-bloqueado] td'))).toBe('42 99999-0001');
    expect(el.querySelector('form[aria-label="Bloquear contato"]')).toBeNull();
    expect(el.querySelector('button[aria-label^="Desbloquear"]')).toBeNull();
    fixture.destroy();
  });

  it('a equipe vê a mesma tela, e também bloqueia e desbloqueia', async () => {
    const { el, fixture } = await abrir(true);
    expect(texto(el.querySelector('#ignorados-titulo'))).toBe('Não é cliente');
    expect(texto(el.querySelector('#titulo-bloqueios'))).toBe('Pediu para não ser atendido');
    expect(el.querySelector('form[aria-label="Bloquear contato"]')).not.toBeNull();
    expect(el.querySelector('button[aria-label^="Desbloquear"]')).not.toBeNull();
    fixture.destroy();
  });

  it('quem não tem a função das listas não vê nem pede o "Pediu para não ser atendido"', async () => {
    localStorage.clear();
    localStorage.setItem('assistente.token', 'tok');
    localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
    TestBed.configureTestingModule({ providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    TestBed.inject(EuService).eu.set({ tipo: 'usuario', id: 9, login: 'g', nome: 'G', trocar_senha: false, permissoes: {} } as unknown as Eu);
    const fixture = TestBed.createComponent(NumerosIgnorados);
    fixture.componentRef.setInput('numeroId', 3);
    await estabilizar(fixture);
    http.expectNone('/api/atendimento/numeros/3/bloqueios');
    expect((fixture.nativeElement as HTMLElement).querySelector('#titulo-bloqueios')).toBeNull();
    http.match('/api/atendimento/numeros/3/ignorados').forEach((r) => r.flush([]));
    fixture.destroy();
  });
});

describe('textos novos', () => {
  it('nenhum texto novo da O3 usa "clínica"', async () => {
    for (const arquivo of [
      'src/app/numeros/numero/aba-conexao.ts',
      'src/app/cliente/bloqueados-do-numero.ts',
      'src/app/cliente/whatsapp.page.ts',
      'src/app/numeros/numero/rotas-do-numero.ts',
    ]) {
      const fonte = (await lerArquivo(arquivo)).replace(/\/\/.*$/gm, '');
      expect(fonte.toLowerCase(), arquivo).not.toContain('clínica');
    }
  });
});
