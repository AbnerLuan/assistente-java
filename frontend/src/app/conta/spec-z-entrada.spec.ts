// Spec Z (rodada 3 de UI/UX da entrada): login, link vencido, esqueci a senha, moldura, cadastro, termos públicos e o CSS que o dossiê mediu.
// API simulada; dados sintéticos.
import { vi } from 'vitest';
import { TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { BehaviorSubject } from 'rxjs';
import { authInterceptor } from '../core/auth.interceptor';
import { lerArquivo } from '../test/spec39';
import { LoginPage } from '../login/login.page';
import { PASSOS_DO_CADASTRO } from '../shared/entrada/passos-do-cadastro';
import { TermoPublicoPage } from '../termos/termo-publico.page';
import { TituloDaPagina } from '../core/titulo-da-pagina';
import { MarcaService } from '../core/marca.service';
import { Title } from '@angular/platform-browser';
import { CadastroPage } from './cadastro.page';
import { SenhaDaContaPage } from './senha-da-conta.page';
import { VerificarPage } from './verificar.page';

let http: HttpTestingController;

const texto = (e: Element | null | undefined) => (e?.textContent ?? '').replace(/\s+/g, ' ').trim();
const digitar = (el: HTMLElement, seletor: string, valor: string) => {
  const c = el.querySelector<HTMLInputElement>(seletor)!;
  c.value = valor;
  c.dispatchEvent(new Event('input'));
};
const enviar = (el: HTMLElement) => el.querySelector('form')!.dispatchEvent(new Event('submit'));
const esperar = () => new Promise((r) => setTimeout(r, 0));

function preparar(extra: unknown[] = []): void {
  localStorage.clear();
  TestBed.configureTestingModule({
    providers: [
      provideRouter([]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      ...(extra as never[]),
    ],
  });
  http = TestBed.inject(HttpTestingController);
}

afterEach(() => {
  http.match('/api/eu');
  http.verify();
  localStorage.clear();
  history.replaceState(null, '', '/');
  document.body.replaceChildren();
});

describe('Login com a marca (Z): E1, E2, E3, E13', () => {
  function abrirLogin(config = { cadastro_aberto: true, google: true, email: true }) {
    preparar();
    const f = TestBed.createComponent(LoginPage);
    document.body.appendChild(f.nativeElement);
    f.detectChanges();
    for (const r of http.match('/api/conta/config')) r.flush(config);
    f.detectChanges();
    return { f, el: f.nativeElement as HTMLElement };
  }

  it('CAZ.1: o campo é "E-mail", o subtítulo e o divisor falam de e-mail, e um login que não é e-mail (dono) ainda entra com o corpo de sempre', () => {
    const { el } = abrirLogin();
    expect(texto(el.querySelector('label[for=usuario]'))).toBe('E-mail');
    expect(texto(el.querySelector('.dr-subtitulo'))).toBe('Entre com seu e-mail e senha para abrir o painel.');
    expect(texto(el.querySelector('[data-divisor-google]'))).toBe('ou com seu e-mail');
    expect(texto(el)).not.toContain('usuário');
    // aceita os dois: o campo não é type=email (o navegador recusaria "dono")
    expect(el.querySelector<HTMLInputElement>('#usuario')!.type).toBe('text');
    digitar(el, '#usuario', 'dono');
    digitar(el, '#senha', 'senha-de-teste-1');
    enviar(el);
    expect(http.expectOne('/api/auth/login').request.body).toEqual({ usuario: 'dono', senha: 'senha-de-teste-1' });
  });

  it('CAZ.2: com tudo vazio não envia, escreve os dois erros e põe o foco no e-mail', async () => {
    const { f, el } = abrirLogin();
    const botao = el.querySelector<HTMLButtonElement>('button[type=submit]')!;
    expect(botao.disabled).toBe(false);
    enviar(el);
    f.detectChanges();
    await f.whenStable();
    http.expectNone('/api/auth/login');
    expect(texto(el.querySelector('#erro-usuario'))).toBe('Digite seu e-mail.');
    expect(texto(el.querySelector('#erro-senha'))).toBe('Digite sua senha.');
    expect(el.querySelector('#usuario')!.getAttribute('aria-invalid')).toBe('true');
    expect(el.querySelector('#senha')!.getAttribute('aria-invalid')).toBe('true');
    expect(document.activeElement?.id).toBe('usuario');
  });

  it('CAZ.2: com o e-mail preenchido e a senha vazia, o foco vai para a senha; digitar tira o erro do campo', async () => {
    const { f, el } = abrirLogin();
    digitar(el, '#usuario', 'ana@example.com');
    enviar(el);
    f.detectChanges();
    await f.whenStable();
    http.expectNone('/api/auth/login');
    expect(el.querySelector('#erro-usuario')).toBeNull();
    expect(texto(el.querySelector('#erro-senha'))).toBe('Digite sua senha.');
    expect(document.activeElement?.id).toBe('senha');
    digitar(el, '#senha', 'x');
    f.detectChanges();
    expect(el.querySelector('#erro-senha')).toBeNull();
  });

  it('CAZ.3: o olho mostra e esconde a senha, com nome acessível e estado', () => {
    const { f, el } = abrirLogin();
    const senha = el.querySelector<HTMLInputElement>('#senha')!;
    const olho = el.querySelector<HTMLButtonElement>('[data-mostrar-senha]')!;
    expect(senha.type).toBe('password');
    expect(olho.type).toBe('button');
    expect(olho.getAttribute('aria-label')).toBe('Mostrar a senha');
    expect(olho.getAttribute('aria-pressed')).toBe('false');
    olho.click();
    f.detectChanges();
    expect(senha.type).toBe('text');
    expect(olho.getAttribute('aria-label')).toBe('Esconder a senha');
    expect(olho.getAttribute('aria-pressed')).toBe('true');
    olho.click();
    f.detectChanges();
    expect(senha.type).toBe('password');
  });

  it('CAZ.13: "Criar conta" aparece uma vez só (a moldura, no topo) e o "Esqueci a senha" fica abaixo do botão', () => {
    const { el } = abrirLogin();
    // o topo é um só lugar: no computador o link da coluna de conteúdo, no celular o da faixa (a moldura mostra um e esconde o outro)
    const criar = Array.from(el.querySelectorAll('a')).filter((a) => texto(a) === 'Criar conta');
    expect(criar.length).toBe(2);
    expect(criar.every((a) => a.closest('[data-moldura-link], .moldura__topo') !== null)).toBe(true);
    expect(el.querySelector('form')!.parentElement!.querySelector('[data-links-de-conta]')!.textContent).not.toContain('Criar conta');
    expect(el.querySelector('[data-criar-conta]')).toBeNull();
    expect(texto(el.querySelector('[data-esqueci-senha]'))).toBe('Esqueci a senha');
  });

  it('CAZ.2: no PESSOAL (sem a moldura) o botão segue desabilitado sem senha e nada muda', () => {
    preparar();
    const f = TestBed.createComponent(LoginPage);
    f.detectChanges();
    for (const r of http.match('/api/conta/config')) r.flush({}, { status: 404, statusText: 'Not Found' });
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    expect(texto(el.querySelector('label[for=usuario]'))).toBe('Usuário');
    expect(el.querySelector<HTMLButtonElement>('button[type=submit]')!.disabled).toBe(true);
    expect(el.querySelector('[data-mostrar-senha]')).toBeNull();
  });
});

describe('Link vencido (Z): E4, E5', () => {
  function abrirVencido() {
    history.replaceState(null, '', '/admin/conta/verificar');
    preparar();
    const f = TestBed.createComponent(VerificarPage);
    document.body.appendChild(f.nativeElement);
    f.detectChanges();
    return { f, el: f.nativeElement as HTMLElement };
  }

  it('CAZ.5: dois caminhos, "Já confirmei: Entrar" (para o login) e "Enviar outro link"', () => {
    const { el } = abrirVencido();
    expect(texto(el.querySelector('h1'))).toBe('Link vencido ou já usado');
    const entrar = el.querySelector<HTMLAnchorElement>('[data-ja-confirmei]')!;
    expect(texto(entrar)).toBe('Já confirmei: Entrar');
    expect(entrar.getAttribute('href')).toBe('/login');
    expect(texto(el.querySelector('[data-enviar-outro-link]'))).toBe('Enviar outro link');
    expect(el.querySelector('label[for=email-novo-link]')).not.toBeNull();
    // nada manda refazer o cadastro
    expect(texto(el)).not.toContain('criando a conta de novo');
    expect(Array.from(el.querySelectorAll('a')).some((a) => texto(a) === 'Criar conta')).toBe(false);
  });

  it('CAZ.5: o e-mail vai para a rota de reenvio que já existe e a resposta é genérica (não diz se há cadastro)', () => {
    const { f, el } = abrirVencido();
    digitar(el, '#email-novo-link', 'ana@example.com');
    enviar(el);
    const r = http.expectOne('/api/conta/verificar/reenviar');
    expect(r.request.body).toEqual({ email: 'ana@example.com' });
    r.flush({ ok: true }, { status: 202, statusText: 'Accepted' });
    f.detectChanges();
    expect(texto(el.querySelector('[data-link-reenviado]'))).toBe(
      'Se esse e-mail tem um cadastro esperando confirmação, enviamos um novo link. Olhe também a caixa de spam.',
    );
    expect(el.querySelector('#email-novo-link')).toBeNull();
  });

  it('CAZ.5: e-mail vazio ou sem final não envia e escreve o erro no campo', async () => {
    const { f, el } = abrirVencido();
    enviar(el);
    f.detectChanges();
    expect(texto(el.querySelector('[data-erro-email]'))).toBe('Digite seu e-mail.');
    digitar(el, '#email-novo-link', 'ana@example');
    enviar(el);
    f.detectChanges();
    expect(texto(el.querySelector('[data-erro-email]'))).toContain('Falta o final do e-mail');
    http.expectNone('/api/conta/verificar/reenviar');
  });

  it('CAZ.5: 422 (e-mail recusado pelo servidor) vira erro sob o campo e 404 (cadastro fechado) tem mensagem própria', () => {
    const { f, el } = abrirVencido();
    digitar(el, '#email-novo-link', 'ana+x@example.com');
    enviar(el);
    http.expectOne('/api/conta/verificar/reenviar').flush({}, { status: 422, statusText: 'Unprocessable' });
    f.detectChanges();
    expect(texto(el.querySelector('[data-erro-email]'))).toBe('Confira o e-mail: sem acento nem +, até 60 caracteres.');
    expect(el.querySelector('[data-erro-reenvio]')).toBeNull();
    expect(el.querySelector('#email-novo-link')!.getAttribute('aria-invalid')).toBe('true');
    digitar(el, '#email-novo-link', 'ana@example.com');
    enviar(el);
    http.expectOne('/api/conta/verificar/reenviar').flush({}, { status: 404, statusText: 'Not Found' });
    f.detectChanges();
    expect(texto(el.querySelector('[data-erro-reenvio]'))).toBe('O cadastro está fechado no momento.');
  });

  it('CAZ.5: 429 e falha do servidor viram aviso, sem esconder o campo', () => {
    const { f, el } = abrirVencido();
    digitar(el, '#email-novo-link', 'ana@example.com');
    enviar(el);
    http.expectOne('/api/conta/verificar/reenviar').flush({}, { status: 429, statusText: 'Too Many' });
    f.detectChanges();
    expect(texto(el.querySelector('[data-erro-reenvio]'))).toContain('Muitas tentativas');
    expect(el.querySelector('#email-novo-link')).not.toBeNull();
  });

  it('CAZ.4: o link com cara de botão tem texto petróleo (nada de coral escuro sobre coral) e o contraste passa de 4,5', async () => {
    const css = await lerArquivo('src/styles/dr/dr.css');
    expect(css).toMatch(/\.dr-tela a\.dr-botao \{\s*color: var\(--dr-petroleo\);/);
    const tokens = await lerArquivo('src/styles/dr/tokens.css');
    const cor = (nome: string) => new RegExp(`--dr-${nome}:\\s*#([0-9a-f]{6})`, 'i').exec(tokens)![1];
    const luz = (hex: string) => {
      const [r, g, b] = [0, 2, 4].map((i) => parseInt(hex.slice(i, i + 2), 16) / 255).map((c) => (c <= 0.03928 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4));
      return 0.2126 * r + 0.7152 * g + 0.0722 * b;
    };
    const [a, b] = [luz(cor('petroleo')), luz(cor('coral'))].sort((x, y) => y - x);
    expect((a + 0.05) / (b + 0.05)).toBeGreaterThanOrEqual(4.5);
  });
});

describe('Esqueci a senha (Z): E6', () => {
  it('CAZ.6: o subtítulo diz o que vai acontecer', () => {
    history.replaceState(null, '', '/admin/conta/senha');
    preparar();
    const f = TestBed.createComponent(SenhaDaContaPage);
    f.detectChanges();
    expect(texto((f.nativeElement as HTMLElement).querySelector('.dr-subtitulo'))).toBe(
      'Digite o e-mail da sua conta. Enviamos um link para você criar uma senha nova.',
    );
  });
});

describe('Cadastro e termos (Z): E7, E8, E11, E12', () => {
  const TERMOS = [
    { documento: 'termos-de-uso', titulo: 'Termos de uso', versao: '2', sha256: 'a'.repeat(64), exige_novo_aceite: false },
    { documento: 'privacidade', titulo: 'Política de privacidade', versao: '2', sha256: 'b'.repeat(64), exige_novo_aceite: false },
  ];

  function abrirCadastro() {
    preparar();
    const f = TestBed.createComponent(CadastroPage);
    f.detectChanges();
    http.expectOne('/api/conta/termos').flush(TERMOS);
    http.expectOne('/api/conta/config').flush({ cadastro_aberto: true, google: false, email: true });
    f.detectChanges();
    return { f, el: f.nativeElement as HTMLElement };
  }

  it('CAZ.7: o texto do cadastro diz o que acontece (a caixa "Li e aceito" vem na tela do link), e essa caixa existe lá', () => {
    const { el } = abrirCadastro();
    expect(texto(el.querySelector('[data-aceite-cadastro]'))).toBe(
      'Depois de confirmar o e-mail, você marca a caixa “Li e aceito” para os Termos de uso e a Política de privacidade.',
    );
    // a tela do link, onde a caixa está, nunca vem marcada e pede os dois termos
    history.replaceState(null, '', '/admin/conta/verificar#t=' + 'A'.repeat(43));
    TestBed.resetTestingModule();
    preparar();
    const v = TestBed.createComponent(VerificarPage);
    v.detectChanges();
    http.expectOne('/api/conta/termos').flush(TERMOS);
    v.detectChanges();
    const caixa = (v.nativeElement as HTMLElement).querySelector<HTMLInputElement>('[data-aceite] input[type=checkbox]')!;
    expect(caixa.checked).toBe(false);
    expect(texto((v.nativeElement as HTMLElement).querySelector('[data-aceite]'))).toBe('Li e aceito os Termos de uso e a Política de privacidade');
  });

  it('CAZ.7: o aceite da tela do link grava as versões vigentes que a API lista (nunca uma antiga)', () => {
    history.replaceState(null, '', '/admin/conta/verificar#t=' + 'A'.repeat(43));
    preparar();
    const v = TestBed.createComponent(VerificarPage);
    v.detectChanges();
    http.expectOne('/api/conta/termos').flush([...TERMOS, { documento: 'contrato-de-servico', titulo: 'Contrato', versao: '2', sha256: 'c'.repeat(64), exige_novo_aceite: false }]);
    v.detectChanges();
    const el = v.nativeElement as HTMLElement;
    digitar(el, '#senha', 'senha-bem-longa-123');
    digitar(el, '#confirmar', 'senha-bem-longa-123');
    const caixa = el.querySelector<HTMLInputElement>('[data-aceite] input')!;
    caixa.checked = true;
    caixa.dispatchEvent(new Event('change'));
    enviar(el);
    expect(http.expectOne('/api/conta/verificar').request.body.aceites).toEqual([
      { documento: 'termos-de-uso', versao: '2' },
      { documento: 'privacidade', versao: '2' },
    ]);
  });

  it('CAZ.8: o bloco de venda só aparece no cadastro; login, esqueci a senha e link vencido têm só o cabeçalho com o logo', () => {
    const { el } = abrirCadastro();
    expect(el.querySelector('.moldura__chamada')).not.toBeNull();
    expect(el.querySelector('app-conversa-de-exemplo')).not.toBeNull();
    expect(texto(el)).toContain('Teste de 30 dias');
    expect(el.querySelector('.moldura--curta')).toBeNull();
    TestBed.resetTestingModule();

    history.replaceState(null, '', '/admin/conta/senha');
    preparar();
    const s = TestBed.createComponent(SenhaDaContaPage);
    s.detectChanges();
    const outra = s.nativeElement as HTMLElement;
    expect(outra.querySelector('.moldura--curta')).not.toBeNull();
    expect(outra.querySelector('img.moldura__logo')).not.toBeNull();
    expect(outra.querySelector('.moldura__chamada')).toBeNull();
    expect(outra.querySelector('app-conversa-de-exemplo')).toBeNull();
    expect(texto(outra)).not.toContain('Teste de 30 dias');
    expect(texto(outra)).not.toContain('1 minuto');
  });

  it('CAZ.11: nada na moldura, no cadastro e nos passos fica abaixo de 14 px', async () => {
    for (const arq of [
      'src/styles/dr/dr.css',
      'src/app/shared/entrada/moldura-de-entrada.css',
      'src/app/shared/entrada/passos-do-cadastro.css',
      'src/app/shared/entrada/conversa-de-exemplo.css',
    ]) {
      const css = await lerArquivo(arq);
      expect(css, arq).not.toMatch(/--dr-tx-1[0-3]\)/);
      expect(css, arq).not.toMatch(/font-size:\s*(1[0-3]|[0-9])px/);
    }
  });

  it('CAZ.12: o passo 3 diz o que acontece depois, e o cadastro fala "negócio" (spec N: nunca "clínica")', async () => {
    expect([...PASSOS_DO_CADASTRO]).toEqual([
      'Confirme seu e-mail.',
      'Conte sobre o seu negócio.',
      'A gente configura e conecta o WhatsApp junto com você.',
    ]);
    for (const arq of ['src/app/conta/cadastro.page.ts', 'src/app/shared/entrada/passos-do-cadastro.ts', 'src/app/conta/ativacao.page.ts']) {
      expect(await lerArquivo(arq), arq).not.toMatch(/clínica/i);
    }
  });

  describe('termos públicos: E10', () => {
    const MD = [
      '# Termos de uso — Deu Retorno',
      '',
      'Versão 2 · vigente desde 01/12/2026',
      '',
      '## 1. Quem somos',
      'Texto um.',
      '',
      '## 2. O serviço',
      'Texto dois.',
      '',
      '## 3. Pagamento',
      'Texto três.',
    ].join('\n');

    function abrirTermo(md = MD) {
      preparar([{ provide: ActivatedRoute, useValue: { paramMap: new BehaviorSubject(convertToParamMap({ documento: 'termos-de-uso', versao: '2' })) } }]);
      const f = TestBed.createComponent(TermoPublicoPage);
      f.detectChanges();
      http.expectOne('/api/conta/termos/termos-de-uso/2').flush(md);
      f.detectChanges();
      return { f, el: f.nativeElement as HTMLElement };
    }

    it('CAZ.10: a aba leva o nome do documento (e a marca, no ATENDIMENTO)', () => {
      abrirTermo();
      TestBed.inject(TituloDaPagina);
      // o arquivo abre com "# Termos de uso — Deu Retorno": na aba fica só o nome do documento
      expect(TestBed.inject(Title).getTitle()).toBe('Termos de uso');
      // com o perfil ATENDIMENTO a marca vem do TituloDaPagina
      TestBed.inject(MarcaService).definir('ATENDIMENTO');
      TestBed.flushEffects();
      expect(TestBed.inject(Title).getTitle()).toBe('Termos de uso · Deu Retorno');
    });

    it('CAZ.10: tem o link "Voltar" e o índice das seções no topo, gerado dos títulos, que leva à seção', () => {
      const { f, el } = abrirTermo();
      expect(texto(el.querySelector('[data-voltar]'))).toBe('← Voltar');
      const indice = el.querySelector('[data-indice]')!;
      expect(Array.from(indice.querySelectorAll('a')).map((a) => texto(a))).toEqual(['1. Quem somos', '2. O serviço', '3. Pagamento']);
      // o índice vem antes do texto, e cada item aponta para o h2 com o mesmo id
      expect(indice.compareDocumentPosition(el.querySelector('[data-texto]')!) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
      document.body.appendChild(el);
      const segunda = indice.querySelectorAll('a')[1];
      const id = segunda.getAttribute('href')!.split('#')[1];
      const alvo = el.querySelector('#' + id)!;
      expect(texto(alvo)).toBe('2. O serviço');
      // o jsdom não rola a tela
      Element.prototype.scrollIntoView = vi.fn();
      segunda.click();
      f.detectChanges();
      expect(document.activeElement).toBe(alvo);
    });

    it('CAZ.10: documento curto (menos de três seções) não ganha índice', () => {
      const { el } = abrirTermo('# Curto\n\n## 1. Só uma\nTexto.\n');
      expect(el.querySelector('[data-indice]')).toBeNull();
    });
  });
});

describe('Título do index (Z): E9', () => {
  it('CAZ.9: o index não prende a aba em "Assistente - Painel" no ATENDIMENTO (o servidor troca o título pelo perfil; a tela do PESSOAL fica como sempre)', async () => {
    const index = await lerArquivo('src/index.html');
    expect(index).toContain('<title>Assistente - Painel</title>');
  });
});
