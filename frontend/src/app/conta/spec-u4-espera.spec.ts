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
    expect(pronto).toContain('celular da clínica');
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
