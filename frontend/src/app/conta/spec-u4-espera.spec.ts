import { TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { authInterceptor } from '../core/auth.interceptor';
import { AguardandoPage } from './aguardando.page';

let http: HttpTestingController;

function abrir(formulario: 'nenhum' | 'rascunho' | 'enviado', whatsapp: string | null = null) {
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [
      provideRouter([]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
    ],
  });
  http = TestBed.inject(HttpTestingController);
  const f = TestBed.createComponent(AguardandoPage);
  f.detectChanges();
  http.expectOne('/api/conta/situacao').flush({
    situacao: 'pendente',
    formulario,
    aceites_pendentes: [],
    suporte: { email: 'contato@deuretorno.com.br', whatsapp },
  });
  f.detectChanges();
  return f.nativeElement as HTMLElement;
}

afterEach(() => {
  http.verify();
  localStorage.clear();
});

describe('Tela de espera (U4)', () => {
  it('CAU4.1 enviado: o que acontece, o prazo, o que deixar pronto e o contato', () => {
    const el = abrir('enviado');
    expect(el.querySelector('.dr-subtitulo')?.textContent).toContain('configurando a IA');
    expect(el.querySelector('[data-prazo]')?.textContent).toContain('em até 24 horas');
    const pronto = el.querySelector('[data-deixe-pronto]')?.textContent ?? '';
    expect(pronto).toContain('celular com o WhatsApp que vai ser conectado');
    expect(pronto).toContain('QR Code');
    expect(pronto).toContain('instruções da IA');
    expect(el.querySelector('[data-suporte]')).not.toBeNull();
  });

  it('CAU4.1 antes do envio: leva ao formulário e não mostra o bloco', () => {
    for (const estado of ['nenhum', 'rascunho'] as const) {
      TestBed.resetTestingModule();
      const el = abrir(estado);
      expect(el.querySelector('[data-preencher]')?.getAttribute('href')).toBe('/conta/ativacao');
      expect(el.querySelector('.dr-subtitulo')?.textContent).not.toContain('configurando a IA');
      expect(el.querySelector('[data-proximos-passos]')).toBeNull();
      expect(el.querySelector('[data-prazo]')).toBeNull();
      expect(el.querySelector('[data-deixe-pronto]')).toBeNull();
      http.verify();
    }
  });

  it('CAU4.2 o e-mail do suporte aparece sempre e sem WhatsApp não há link wa.me', () => {
    const el = abrir('enviado', null);
    const email = el.querySelector<HTMLAnchorElement>('[data-suporte-email]')!;
    expect(email.getAttribute('href')).toBe('mailto:contato@deuretorno.com.br');
    expect(email.textContent).toContain('e-mail');
    expect(el.querySelector('[data-suporte-whatsapp]')).toBeNull();
  });

  it('CAU4.3 com o WhatsApp configurado mostra o link wa.me', () => {
    const el = abrir('enviado', '5511999990000');
    expect(el.querySelector('[data-suporte-whatsapp]')?.getAttribute('href')).toBe(
      'https://wa.me/5511999990000',
    );
    expect(el.querySelector('[data-suporte-email]')).not.toBeNull();
  });
});

// Spec Q1, A3 (CAQ1.2): a tela percebe a aprovação sozinha, com relógio falso, e para de consultar ao destruir
describe('Tela de espera percebe a aprovação (Q1, A3)', () => {
  function abrirPendente() {
    vi.useFakeTimers({ toFake: ['setTimeout', 'setInterval', 'clearTimeout', 'clearInterval', 'Date'] });
    localStorage.setItem('assistente.token', 'tok');
    localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
    const f = TestBed.createComponent(AguardandoPage);
    f.detectChanges();
    http.expectOne('/api/conta/situacao').flush(situacao('pendente'));
    f.detectChanges();
    return f;
  }

  function situacao(s: string) {
    return {
      situacao: s,
      formulario: 'enviado',
      aceites_pendentes: [],
      suporte: { email: 'contato@deuretorno.com.br', whatsapp: null },
    };
  }

  afterEach(() => vi.useRealTimers());

  it('CAQ1.2: em análise, depois de 30 s a equipe aprova e a tela mostra "Sua conta foi ativada" e "Entrar no painel"', () => {
    const f = abrirPendente();
    const el = f.nativeElement as HTMLElement;
    expect(el.querySelector('[data-em-analise]')).not.toBeNull();

    vi.advanceTimersByTime(29_999);
    http.expectNone('/api/conta/situacao');
    vi.advanceTimersByTime(1);
    http.expectOne('/api/conta/situacao').flush(situacao('pendente'));
    f.detectChanges();
    expect(el.querySelector('[data-conta-ativada]')).toBeNull();

    vi.advanceTimersByTime(30_000);
    http.expectOne('/api/conta/situacao').flush(situacao('ativo'));
    f.detectChanges();
    expect(el.querySelector('[data-conta-ativada]')?.textContent).toContain('Sua conta foi ativada');
    expect(el.querySelector('[data-entrar-no-painel]')?.textContent).toContain('Entrar no painel');
    expect(el.querySelector('[data-em-analise]')).toBeNull();
    // ativada, não consulta mais
    vi.advanceTimersByTime(60_000);
    http.expectNone('/api/conta/situacao');
    f.destroy();
  });

  it('A3: ao voltar o foco para a aba consulta na hora', () => {
    const f = abrirPendente();
    document.dispatchEvent(new Event('visibilitychange'));
    http.expectOne('/api/conta/situacao').flush(situacao('ativo'));
    f.detectChanges();
    expect((f.nativeElement as HTMLElement).querySelector('[data-conta-ativada]')).not.toBeNull();
    f.destroy();
  });

  it('A3: ao destruir a tela a consulta para; falha de uma consulta não derruba a tela', () => {
    const f = abrirPendente();
    vi.advanceTimersByTime(30_000);
    http.expectOne('/api/conta/situacao').flush('erro', { status: 500, statusText: 'x' });
    f.detectChanges();
    expect((f.nativeElement as HTMLElement).querySelector('[data-em-analise]')).not.toBeNull();
    f.destroy();
    vi.advanceTimersByTime(120_000);
    document.dispatchEvent(new Event('visibilitychange'));
    http.expectNone('/api/conta/situacao');
  });
});
