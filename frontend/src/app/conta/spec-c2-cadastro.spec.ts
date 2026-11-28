// Spec C, C2: as telas do cadastro por e-mail (cadastro sem senha, verificar com a senha de quem abre o link, senha esquecida, aguardando, links no login). API simulada; dados sintéticos.
import { TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter, Router } from '@angular/router';
import { authInterceptor } from '../core/auth.interceptor';
import { AguardandoPage } from './aguardando.page';
import { CadastroPage } from './cadastro.page';
import { LinksDeConta } from './links-de-conta';
import { SenhaDaContaPage } from './senha-da-conta.page';
import { VerificarPage } from './verificar.page';

const TERMOS = [
  { documento: 'termos-de-uso', titulo: 'Termos de uso', versao: '1', sha256: 'a'.repeat(64), exige_novo_aceite: false },
  { documento: 'privacidade', titulo: 'Política de privacidade', versao: '1', sha256: 'b'.repeat(64), exige_novo_aceite: false },
  { documento: 'contrato-de-servico', titulo: 'Contrato', versao: '1', sha256: 'c'.repeat(64), exige_novo_aceite: false },
];

let http: HttpTestingController;

function preparar(): void {
  TestBed.configureTestingModule({
    providers: [provideRouter([]), provideHttpClient(withInterceptors([authInterceptor])), provideHttpClientTesting()],
  });
  http = TestBed.inject(HttpTestingController);
}

const digitar = (el: HTMLElement, seletor: string, valor: string) => {
  const campo = el.querySelector<HTMLInputElement>(seletor)!;
  campo.value = valor;
  campo.dispatchEvent(new Event('input'));
};

afterEach(() => {
  http.verify();
  localStorage.clear();
  history.replaceState(null, '', '/');
});

describe('Cadastro (C2)', () => {
  it('manda nome, e-mail e os dois aceites, sem senha, e mostra "verifique seu e-mail"', () => {
    preparar();
    const f = TestBed.createComponent(CadastroPage);
    f.detectChanges();
    // os termos vigentes (links da frase do aceite) e a config pública (botão do Google, C4)
    http.expectOne('/api/conta/termos').flush(TERMOS);
    http.expectOne('/api/conta/config').flush({ cadastro_aberto: true, google: false, email: true });
    const el = f.nativeElement as HTMLElement;
    // o cadastro não pede senha nem aceite: quem abre o link do e-mail escolhe a senha e aceita
    expect(el.querySelector('input[type=password]')).toBeNull();
    expect(el.querySelector('input[type=checkbox]')).toBeNull();
    digitar(el, '#nome', 'Dra. Ana');
    digitar(el, '#email', 'ana@clinica.com.br');
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    const r = http.expectOne('/api/conta/cadastro');
    expect(r.request.body).toEqual({ nome: 'Dra. Ana', email: 'ana@clinica.com.br', site: '' });
    r.flush({ ok: true }, { status: 202, statusText: 'Accepted' });
    f.detectChanges();
    expect(el.querySelector('[data-verifique]')).not.toBeNull();
  });
});

describe('Verificar o e-mail (C2)', () => {
  function abrirVerificar(token = 'A'.repeat(43)) {
    history.replaceState(null, '', '/admin/conta/verificar#t=' + token);
    preparar();
    const f = TestBed.createComponent(VerificarPage);
    f.detectChanges();
    http.expectOne('/api/conta/termos').flush(TERMOS);
    f.detectChanges();
    return f;
  }
  const aceitar = (el: HTMLElement) => {
    const caixa = el.querySelector<HTMLInputElement>('input[type=checkbox]')!;
    caixa.checked = true;
    caixa.dispatchEvent(new Event('change'));
  };

  it('tira o token da barra, pede a senha e os aceites e manda tudo junto; a sessão vai para a tela de espera', () => {
    const f = abrirVerificar();
    const navegar = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
    expect(location.hash).toBe('');
    const el = f.nativeElement as HTMLElement;
    expect(el.querySelectorAll('[data-aceite] a').length).toBe(2);
    digitar(el, '#senha', 'senha-de-quem-abriu-1');
    digitar(el, '#confirmar', 'senha-de-quem-abriu-1');
    aceitar(el);
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    const r = http.expectOne('/api/conta/verificar');
    expect(r.request.body).toEqual({
      token: 'A'.repeat(43),
      senha: 'senha-de-quem-abriu-1',
      aceites: [
        { documento: 'termos-de-uso', versao: '1' },
        { documento: 'privacidade', versao: '1' },
      ],
    });
    r.flush({ token: 'tok', expira_em: new Date(Date.now() + 3_600_000).toISOString() });
    // a sessão nova dispara a leitura de /api/eu (o guard das telas espera por ela)
    http.match('/api/eu').forEach((p) => p.flush({ tipo: 'usuario', id: 1, login: 'x', nome: 'x', trocar_senha: false, perfil: 'ATENDIMENTO', permissoes: {} }));
    expect(navegar).toHaveBeenCalledWith('/conta/aguardando');
  });

  it('sem aceitar os termos, com senha curta ou diferente da confirmação não envia; o link vencido (410) mostra o aviso', () => {
    const f = abrirVerificar('B'.repeat(43));
    const el = f.nativeElement as HTMLElement;
    digitar(el, '#senha', 'curta');
    digitar(el, '#confirmar', 'curta');
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    f.detectChanges();
    expect(el.querySelector('[data-erro]')).not.toBeNull();
    digitar(el, '#senha', 'senha-bem-longa-123');
    digitar(el, '#confirmar', 'senha-bem-longa-123');
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    f.detectChanges();
    expect(el.querySelector('[data-erro]')?.textContent).toContain('Aceite os termos');
    aceitar(el);
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    http.expectOne('/api/conta/verificar').flush({ detail: 'link_vencido' }, { status: 410, statusText: 'Gone' });
    f.detectChanges();
    expect(el.querySelector('[data-link-vencido]')).not.toBeNull();
  });

  it('sem token na barra mostra o link vencido e não pede os termos', () => {
    preparar();
    const f = TestBed.createComponent(VerificarPage);
    f.detectChanges();
    expect((f.nativeElement as HTMLElement).querySelector('[data-link-vencido]')).not.toBeNull();
  });
});

describe('Senha esquecida (C2)', () => {
  it('sem token pede o e-mail e mostra a mesma resposta', () => {
    preparar();
    const f = TestBed.createComponent(SenhaDaContaPage);
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    digitar(el, '#email', 'ana@clinica.com.br');
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    const r = http.expectOne('/api/conta/senha/esqueci');
    expect(r.request.body).toEqual({ email: 'ana@clinica.com.br' });
    r.flush({ ok: true }, { status: 202, statusText: 'Accepted' });
    f.detectChanges();
    expect(el.querySelector('[data-pronto]')).not.toBeNull();
  });

  it('com o #t= do link troca a senha', () => {
    history.replaceState(null, '', '/admin/conta/senha#t=' + 'C'.repeat(43));
    preparar();
    const f = TestBed.createComponent(SenhaDaContaPage);
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    digitar(el, '#senha', 'outra-senha-forte-123');
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    const r = http.expectOne('/api/conta/senha/redefinir');
    expect(r.request.body).toEqual({ token: 'C'.repeat(43), senha: 'outra-senha-forte-123' });
    r.flush({ ok: true });
    f.detectChanges();
    expect(el.querySelector('[data-pronto]')).not.toBeNull();
  });
});

describe('Aguardando ativação e links do login (C2)', () => {
  it('a tela de espera fica enquanto a conta está pendente e vai ao painel quando ativa', () => {
    localStorage.setItem('assistente.token', 'tok');
    localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
    preparar();
    const navegar = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
    const f = TestBed.createComponent(AguardandoPage);
    f.detectChanges();
    http.expectOne('/api/conta/situacao').flush({ situacao: 'pendente', formulario: 'nenhum', aceites_pendentes: [] });
    f.detectChanges();
    expect((f.nativeElement as HTMLElement).querySelector('[data-aguardando]')).not.toBeNull();
    expect(navegar).not.toHaveBeenCalled();
  });

  it('os links só aparecem com o cadastro aberto', () => {
    preparar();
    const f = TestBed.createComponent(LinksDeConta);
    f.detectChanges();
    http.expectOne('/api/conta/config').flush({ cadastro_aberto: false, google: false, email: false });
    f.detectChanges();
    expect((f.nativeElement as HTMLElement).querySelector('[data-links-de-conta]')).toBeNull();
    const g = TestBed.createComponent(LinksDeConta);
    g.detectChanges();
    http.expectOne('/api/conta/config').flush({ cadastro_aberto: true, google: false, email: true });
    g.detectChanges();
    expect((g.nativeElement as HTMLElement).querySelector('[data-criar-conta]')).not.toBeNull();
    expect((g.nativeElement as HTMLElement).querySelector('[data-esqueci-senha]')).not.toBeNull();
  });
});

describe('Novo cliente com convite por e-mail (C2, D12)', () => {
  it('com senha_temporaria null mostra "Convite enviado" e nem a senha nem o botão Copiar', async () => {
    const { NovoClientePage } = await import('../equipe/novo-cliente.page');
    localStorage.setItem('assistente.token', 'tok');
    localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
    preparar();
    const f = TestBed.createComponent(NovoClientePage);
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    digitar(el, '#cliente-nome', 'Clínica Convidada');
    digitar(el, '#cliente-responsavel', 'Dra. Bia');
    digitar(el, '#cliente-email', 'bia@clinica.example');
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    http
      .expectOne('/api/equipe/clientes')
      .flush({ cliente_id: 9, usuario_id: 4, login: 'bia@clinica.example', senha_temporaria: null }, { status: 201, statusText: 'Created' });
    f.detectChanges();
    expect(el.querySelector('[data-convite]')?.textContent).toContain('Convite enviado para bia@clinica.example');
    expect(el.querySelector('[data-senha]')).toBeNull();
    expect(el.querySelector('[data-copiar]')).toBeNull();
    expect(el.querySelector('[data-aceite]')).not.toBeNull();
  });
});
