// Spec Y: a tela de cadastro com a marca Deu Retorno (moldura de duas colunas, validação ao sair do campo, estados de envio,
// falha que mantém os dados e "Confira seu e-mail" com o reenvio contado). API simulada; dados sintéticos.
import { TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { vi } from 'vitest';
import { authInterceptor } from '../core/auth.interceptor';
import { CadastroPage } from './cadastro.page';

const TERMOS = [
  { documento: 'termos-de-uso', titulo: 'Termos de uso', versao: '1', sha256: 'a'.repeat(64), exige_novo_aceite: false },
  { documento: 'privacidade', titulo: 'Política de privacidade', versao: '1', sha256: 'b'.repeat(64), exige_novo_aceite: false },
];

let http: HttpTestingController;

function abrir(google = false, termos: unknown = TERMOS) {
  TestBed.configureTestingModule({
    providers: [provideRouter([]), provideHttpClient(withInterceptors([authInterceptor])), provideHttpClientTesting()],
  });
  http = TestBed.inject(HttpTestingController);
  const f = TestBed.createComponent(CadastroPage);
  f.detectChanges();
  const t = http.expectOne('/api/conta/termos');
  if (Array.isArray(termos)) t.flush(termos);
  else t.flush({}, { status: 500, statusText: 'Erro' });
  http.expectOne('/api/conta/config').flush({ cadastro_aberto: true, google, email: true });
  f.detectChanges();
  return { f, el: f.nativeElement as HTMLElement };
}

const campo = (el: HTMLElement, id: string) => el.querySelector<HTMLInputElement>('#' + id)!;
function digitar(el: HTMLElement, id: string, valor: string) {
  campo(el, id).value = valor;
  campo(el, id).dispatchEvent(new Event('input'));
}
const sair = (el: HTMLElement, id: string) => campo(el, id).dispatchEvent(new Event('blur'));
const enviar = (el: HTMLElement) => el.querySelector('form')!.dispatchEvent(new Event('submit'));
const texto = (e: Element | null | undefined) => (e?.textContent ?? '').replace(/\s+/g, ' ').trim();

afterEach(() => {
  http.verify();
  vi.useRealTimers();
});

describe('Cadastro com a marca (Y): estrutura', () => {
  it('main e h1 únicos, rótulos ligados aos campos, logo do kit, um só botão coral e os três passos', () => {
    const { el } = abrir();
    expect(el.querySelectorAll('main').length).toBe(1);
    expect(el.querySelectorAll('h1').length).toBe(1);
    expect(texto(el.querySelector('h1'))).toBe('Crie sua conta');
    expect(el.querySelector('label[for=nome]')).not.toBeNull();
    expect(el.querySelector('label[for=email]')).not.toBeNull();
    expect(campo(el, 'nome').getAttribute('autocomplete')).toBe('name');
    const email = campo(el, 'email');
    expect([email.type, email.getAttribute('autocomplete'), email.getAttribute('inputmode')]).toEqual(['email', 'email', 'email']);
    expect(email.getAttribute('placeholder')).toBe('voce@seunegocio.com.br');
    expect(email.getAttribute('aria-describedby')).toBe('dica-email');
    // o logo é o SVG do kit, nunca o nome digitado
    const logo = el.querySelector<HTMLImageElement>('img.moldura__logo')!;
    expect(logo.getAttribute('src')).toBe('/admin/marca/deu-retorno-logo-horizontal-negativo.svg');
    expect(logo.alt).toBe('Deu Retorno');
    // um único botão principal (coral) na tela
    expect(el.querySelectorAll('.dr-botao:not(.dr-botao--contorno)').length).toBe(1);
    expect(texto(el.querySelector('button[type=submit]'))).toBe('Criar minha conta');
    expect(texto(el)).toContain('30 dias de teste. A cobrança só começa no dia 31.');
    expect(Array.from(el.querySelectorAll('.passos__texto')).map(texto)).toEqual([
      'Confirme seu e-mail.',
      'Conte sobre o seu negócio.',
      'A gente configura e conecta o WhatsApp junto com você.',
    ]);
    // "Já tem conta? Entrar" leva ao login
    expect(el.querySelector('[data-moldura-link] a')?.getAttribute('href')).toBe('/login');
    // a seta decorativa fica fora da árvore de acessibilidade
    expect(el.querySelector('svg.moldura__seta')?.getAttribute('aria-hidden')).toBe('true');
  });

  it('sem Google na config, nem o botão nem o divisor aparecem', () => {
    const { el } = abrir(false);
    expect(el.querySelector('[data-entrar-google]')).toBeNull();
    expect(el.querySelector('[data-divisor-google]')).toBeNull();
  });

  it('a frase do aceite liga às versões vigentes dos termos; se a consulta falha, fica sem link', () => {
    const { el } = abrir();
    const links = Array.from(el.querySelectorAll<HTMLAnchorElement>('[data-aceite-cadastro] a')).map((a) => a.getAttribute('href'));
    expect(links).toEqual(['/termos/termos-de-uso/1', '/termos/privacidade/1']);
    expect(texto(el.querySelector('[data-aceite-cadastro]'))).toBe(
      'Depois de confirmar o e-mail, você marca a caixa “Li e aceito” para os Termos de uso e a Política de privacidade.',
    );
    TestBed.resetTestingModule();
    const sem = abrir(false, null);
    expect(sem.el.querySelectorAll('[data-aceite-cadastro] a').length).toBe(0);
    expect(texto(sem.el.querySelector('[data-aceite-cadastro]'))).toContain('Termos de uso e a Política de privacidade.');
  });
});

describe('Cadastro com a marca (Y): validação', () => {
  it('não mostra erro enquanto a pessoa digita pela primeira vez; mostra ao sair do campo e some ao corrigir', () => {
    const { f, el } = abrir();
    digitar(el, 'email', 'ana@clinica');
    f.detectChanges();
    expect(el.querySelector('[data-erro-email]')).toBeNull();
    sair(el, 'email');
    f.detectChanges();
    expect(texto(el.querySelector('[data-erro-email]'))).toBe('Falta o final do e-mail, como em nome@empresa.com.br.');
    expect(campo(el, 'email').getAttribute('aria-invalid')).toBe('true');
    expect(campo(el, 'email').getAttribute('aria-describedby')).toBe('erro-email dica-email');
    digitar(el, 'email', 'ana@clinica.com.br');
    f.detectChanges();
    expect(el.querySelector('[data-erro-email]')).toBeNull();
    expect(campo(el, 'email').getAttribute('aria-invalid')).toBeNull();
    // válido: borda de sucesso e o check
    expect(el.querySelector('.dr-campo--valido #email')).not.toBeNull();
    expect(el.querySelector('.dr-campo--valido [data-check]')).not.toBeNull();
  });

  it('no envio vazio mostra os dois erros, não chama a API e leva o foco ao primeiro campo com erro', () => {
    const { f, el } = abrir();
    document.body.appendChild(el);
    enviar(el);
    f.detectChanges();
    expect(texto(el.querySelector('[data-erro-nome]'))).toBe('Digite seu nome.');
    expect(texto(el.querySelector('[data-erro-email]'))).toBe('Digite seu e-mail.');
    expect(document.activeElement).toBe(campo(el, 'nome'));
    http.expectNone('/api/conta/cadastro');
    el.remove();
  });

  it('só espaços no nome contam como vazio', () => {
    const { f, el } = abrir();
    digitar(el, 'nome', '   ');
    sair(el, 'nome');
    f.detectChanges();
    expect(texto(el.querySelector('[data-erro-nome]'))).toBe('Digite seu nome.');
  });
});

describe('Cadastro com a marca (Y): envio', () => {
  function preencher(el: HTMLElement) {
    digitar(el, 'nome', 'Dra. Ana');
    digitar(el, 'email', 'ana@clinica.com.br');
  }

  it('enviando: botão desabilitado com aria-busy e "Criando sua conta…"; o segundo envio não sai', () => {
    const { f, el } = abrir();
    preencher(el);
    enviar(el);
    f.detectChanges();
    const botao = el.querySelector<HTMLButtonElement>('button[type=submit]')!;
    expect(botao.disabled).toBe(true);
    expect(botao.getAttribute('aria-busy')).toBe('true');
    expect(texto(botao)).toBe('Criando sua conta…');
    enviar(el);
    const r = http.expectOne('/api/conta/cadastro');
    expect(r.request.body).toEqual({ nome: 'Dra. Ana', email: 'ana@clinica.com.br', site: '' });
    r.flush({ ok: true }, { status: 202, statusText: 'Accepted' });
  });

  it('falha do servidor: aviso acima do botão com role=alert e os campos com o que foi digitado', () => {
    const { f, el } = abrir();
    preencher(el);
    enviar(el);
    http.expectOne('/api/conta/cadastro').flush({ detail: 'x' }, { status: 500, statusText: 'Erro' });
    f.detectChanges();
    const aviso = el.querySelector('[data-erro]')!;
    expect(aviso.getAttribute('role')).toBe('alert');
    expect(texto(aviso)).toBe('Não deu para criar a conta agora. Seus dados continuam aqui: tente de novo em instantes.');
    // o aviso vem antes do botão
    expect(aviso.compareDocumentPosition(el.querySelector('button[type=submit]')!) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(campo(el, 'nome').value).toBe('Dra. Ana');
    expect(campo(el, 'email').value).toBe('ana@clinica.com.br');
    expect(el.querySelector<HTMLButtonElement>('button[type=submit]')!.disabled).toBe(false);
  });

  it('sem conexão (status 0) também mostra a falha sem detalhe técnico', () => {
    const { f, el } = abrir();
    preencher(el);
    enviar(el);
    http.expectOne('/api/conta/cadastro').error(new ProgressEvent('error'));
    f.detectChanges();
    expect(texto(el.querySelector('[data-erro]'))).toContain('Não deu para criar a conta agora.');
  });

  it('sucesso: "Confira seu e-mail" com o endereço, reenvio contado de 0:45 e depois liberado', () => {
    vi.useFakeTimers();
    const { f, el } = abrir();
    preencher(el);
    enviar(el);
    http.expectOne('/api/conta/cadastro').flush({ ok: true }, { status: 202, statusText: 'Accepted' });
    f.detectChanges();
    expect(texto(el.querySelector('h1'))).toBe('Confira seu e-mail');
    expect(el.querySelectorAll('h1').length).toBe(1);
    expect(texto(el.querySelector('[data-email-enviado]'))).toBe('ana@clinica.com.br');
    const reenviar = () => el.querySelector<HTMLButtonElement>('[data-reenviar]')!;
    expect(texto(reenviar())).toBe('Reenviar em 0:45');
    expect(reenviar().disabled).toBe(true);
    vi.advanceTimersByTime(1000);
    f.detectChanges();
    expect(texto(reenviar())).toBe('Reenviar em 0:44');
    vi.advanceTimersByTime(44_000);
    f.detectChanges();
    expect(texto(reenviar())).toBe('Reenviar e-mail');
    expect(reenviar().disabled).toBe(false);
    // o primeiro passo marcado "Agora"
    expect(texto(el.querySelector('.passos__item--atual'))).toContain('Confirme seu e-mail.');
    expect(texto(el.querySelector('.passos__agora'))).toBe('Agora');
    // reenviar chama a API e volta a contar
    reenviar().click();
    const r = http.expectOne('/api/conta/verificar/reenviar');
    expect(r.request.body).toEqual({ email: 'ana@clinica.com.br' });
    r.flush({ ok: true }, { status: 202, statusText: 'Accepted' });
    f.detectChanges();
    expect(texto(reenviar())).toBe('Reenviar em 0:45');
  });

  it('"Usar outro e-mail" volta ao formulário com o que foi digitado', () => {
    const { f, el } = abrir();
    preencher(el);
    enviar(el);
    http.expectOne('/api/conta/cadastro').flush({ ok: true }, { status: 202, statusText: 'Accepted' });
    f.detectChanges();
    el.querySelector<HTMLAnchorElement>('[data-outro-email]')!.click();
    f.detectChanges();
    // o formulário volta e o botão do Google consulta a config de novo
    http.expectOne('/api/conta/config').flush({ cadastro_aberto: true, google: false, email: true });
    expect(texto(el.querySelector('h1'))).toBe('Crie sua conta');
    expect(campo(el, 'nome').value).toBe('Dra. Ana');
    expect(campo(el, 'email').value).toBe('ana@clinica.com.br');
  });
});
