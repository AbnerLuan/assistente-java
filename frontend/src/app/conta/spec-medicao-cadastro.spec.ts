// Spec medicao-do-cadastro: eventos cadastro_criado e email_confirmado (Umami, sem cookies) e CompleteRegistration (pixel da Meta, só depois do "Aceitar"), tudo desligado por
// padrão e com a origem do acesso. API simulada; nenhum script de verdade é baixado (o <script> só é inspecionado e o "load" é disparado à mão); dados sintéticos.
import { TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter, Router } from '@angular/router';
import { vi } from 'vitest';
import { authInterceptor } from '../core/auth.interceptor';
import { MarcaService } from '../core/marca.service';
import { CHAVE_DA_ORIGEM, CHAVE_DO_CONSENTIMENTO, MedicaoService, origemDaBusca, valorSeguro } from '../core/medicao.service';
import { CadastroPage } from './cadastro.page';
import { TermosPage } from './termos.page';
import { VerificarPage } from './verificar.page';

const TERMOS = [
  { documento: 'termos-de-uso', titulo: 'Termos de uso', versao: '2', sha256: 'a'.repeat(64), exige_novo_aceite: false },
  { documento: 'privacidade', titulo: 'Política de privacidade', versao: '2', sha256: 'b'.repeat(64), exige_novo_aceite: false },
];
const UMAMI = { umami: { script_url: 'https://metricas.exemplo.com/script.js', website_id: '0b9c7a52-1f3e-4d6a-8c2b-5e7d9f1a3b40' } };
const PIXEL = { meta_pixel: { id: '123456789012345' } };

type Janela = Window & { umami?: { track: (e: string, d?: unknown) => void }; fbq?: unknown; _fbq?: unknown };
const janela = () => window as unknown as Janela;
let http: HttpTestingController;

function preparar(busca = '') {
  history.replaceState(null, '', '/admin/cadastro' + busca);
  TestBed.configureTestingModule({
    providers: [provideRouter([]), provideHttpClient(withInterceptors([authInterceptor])), provideHttpClientTesting()],
  });
  http = TestBed.inject(HttpTestingController);
  return TestBed.inject(MedicaoService);
}

const scripts = () => Array.from(document.head.querySelectorAll('script'));
const doUmami = () => scripts().filter((s) => s.hasAttribute('data-website-id'));
const daMeta = () => scripts().filter((s) => s.src.includes('connect.facebook.net'));
const texto = (e: Element | null | undefined) => (e?.textContent ?? '').replace(/\s+/g, ' ').trim();

// O Umami "carrega": o teste põe o objeto no lugar do script real e dispara o load
async function carregarUmami() {
  const track = vi.fn();
  janela().umami = { track };
  doUmami().forEach((s) => s.dispatchEvent(new Event('load')));
  await Promise.resolve();
  await Promise.resolve();
  return track;
}

function abrirCadastro() {
  const f = TestBed.createComponent(CadastroPage);
  f.detectChanges();
  http.expectOne('/api/conta/termos').flush(TERMOS);
  http.expectOne('/api/conta/config').flush({ cadastro_aberto: true, google: false, email: true });
  f.detectChanges();
  return { f, el: f.nativeElement as HTMLElement };
}

function preencherEEnviar(el: HTMLElement) {
  for (const [id, v] of [['nome', 'Dra. Ana'], ['email', 'ana@clinica.com.br']]) {
    const c = el.querySelector<HTMLInputElement>('#' + id)!;
    c.value = v;
    c.dispatchEvent(new Event('input'));
  }
  el.querySelector('form')!.dispatchEvent(new Event('submit'));
}

beforeEach(() => {
  localStorage.clear();
  document.head.querySelectorAll('script').forEach((s) => s.remove());
  delete janela().umami;
  delete janela().fbq;
  delete janela()._fbq;
});

afterEach(() => {
  http?.verify();
  history.replaceState(null, '', '/');
  localStorage.clear();
  document.head.querySelectorAll('script').forEach((s) => s.remove());
  delete janela().umami;
  delete janela().fbq;
  delete janela()._fbq;
});

describe('CAM.1 desligada: nada carrega, nada sai, nada é guardado', () => {
  it('sem o bloco medicao na config, o cadastro e a confirmação não carregam script, não guardam nada e não mostram aviso', () => {
    const medicao = preparar('?utm_source=meta&fbclid=abc');
    medicao.configurar(undefined);
    const { f, el } = abrirCadastro();
    preencherEEnviar(el);
    http.expectOne('/api/conta/cadastro').flush({ ok: true }, { status: 202, statusText: 'Accepted' });
    f.detectChanges();
    expect(scripts().length).toBe(0);
    expect(janela().fbq).toBeUndefined();
    expect(localStorage.length).toBe(0);
    expect(el.querySelector('[data-aviso-cookies]')).toBeNull();
    medicao.registrar('email_confirmado');
    expect(scripts().length).toBe(0);
    expect(localStorage.length).toBe(0);
  });

  it('a config sem o bloco (ou com o bloco vazio) mantém tudo desligado', () => {
    const medicao = preparar();
    medicao.configurar({});
    medicao.registrar('cadastro_criado');
    expect(scripts().length).toBe(0);
    expect(localStorage.length).toBe(0);
    expect(medicao.avisoVisivel()).toBe(false);
  });

  it('o app lê o bloco da mesma resposta de /api/conta/config da marca: nenhum pedido a mais', () => {
    const medicao = preparar();
    const marca = TestBed.inject(MarcaService);
    marca.iniciar();
    http.expectOne('/api/conta/config').flush({ cadastro_aberto: true, google: false, email: true, medicao: { ...UMAMI } });
    medicao.registrar('cadastro_criado');
    expect(doUmami().length).toBe(1);
  });
});

describe('CAM.2 Umami: eventos do cadastro com a origem', () => {
  it('carrega o script uma vez (https, sem visita automática) e manda cadastro_criado ao criar a conta', async () => {
    const medicao = preparar('?utm_source=instagram&utm_medium=cpc&utm_campaign=lancamento&fbclid=XYZ&origem=hero');
    medicao.configurar(UMAMI);
    const { f, el } = abrirCadastro();
    expect(doUmami().length).toBe(0); // só carrega quando há o que medir
    preencherEEnviar(el);
    http.expectOne('/api/conta/cadastro').flush({ ok: true }, { status: 202, statusText: 'Accepted' });
    f.detectChanges();
    expect(doUmami().length).toBe(1);
    const s = doUmami()[0];
    expect(s.src).toBe(UMAMI.umami.script_url);
    expect(s.getAttribute('data-website-id')).toBe(UMAMI.umami.website_id);
    expect(s.getAttribute('data-auto-track')).toBe('false');
    expect(s.getAttribute('data-exclude-search')).toBe('true');
    expect(s.getAttribute('data-exclude-hash')).toBe('true');
    const track = await carregarUmami();
    expect(track).toHaveBeenCalledWith('cadastro_criado', { fonte: 'instagram', meio: 'cpc', campanha: 'lancamento', local: 'hero' });
    // nunca o identificador de clique, o e-mail ou o nome
    expect(JSON.stringify(track.mock.calls)).not.toMatch(/XYZ|ana@|Ana/);
  });

  it('falha no cadastro não mede nada', () => {
    const medicao = preparar('?utm_source=meta');
    medicao.configurar(UMAMI);
    const { el } = abrirCadastro();
    preencherEEnviar(el);
    http.expectOne('/api/conta/cadastro').flush({ detail: 'x' }, { status: 429, statusText: 'Too Many' });
    expect(doUmami().length).toBe(0);
    expect(localStorage.length).toBe(0);
  });

  it('o evento que chega antes da config espera por ela', async () => {
    const medicao = preparar('?utm_source=google');
    medicao.capturarOrigem();
    medicao.registrar('cadastro_criado');
    expect(doUmami().length).toBe(0);
    medicao.configurar(UMAMI);
    const track = await carregarUmami();
    expect(track).toHaveBeenCalledWith('cadastro_criado', { fonte: 'google' });
  });

  it('o script que não carrega não quebra a tela', async () => {
    const medicao = preparar();
    medicao.configurar(UMAMI);
    medicao.registrar('cadastro_criado');
    doUmami()[0].dispatchEvent(new Event('error'));
    await Promise.resolve();
    await Promise.resolve();
    expect(janela().umami).toBeUndefined();
  });
});

describe('CAM.3 pixel da Meta: só depois do Aceitar', () => {
  it('com o pixel ligado e sem escolha, mostra o aviso e não carrega nada, nem ao criar a conta', () => {
    const medicao = preparar('?utm_source=meta');
    medicao.configurar(PIXEL);
    const { f, el } = abrirCadastro();
    expect(el.querySelector('[data-aviso-cookies]')).not.toBeNull();
    preencherEEnviar(el);
    http.expectOne('/api/conta/cadastro').flush({ ok: true }, { status: 202, statusText: 'Accepted' });
    f.detectChanges();
    expect(daMeta().length).toBe(0);
    expect(janela().fbq).toBeUndefined();
    expect(document.cookie).not.toContain('_fb');
  });

  it('Aceitar carrega o pixel, guarda a escolha e repete CompleteRegistration com a origem', () => {
    const medicao = preparar('?utm_source=meta&utm_campaign=lancamento');
    medicao.configurar(PIXEL);
    const { f, el } = abrirCadastro();
    preencherEEnviar(el);
    http.expectOne('/api/conta/cadastro').flush({ ok: true }, { status: 202, statusText: 'Accepted' });
    f.detectChanges();
    el.querySelector<HTMLButtonElement>('[data-aceitar-cookies]')!.click();
    f.detectChanges();
    expect(localStorage.getItem(CHAVE_DO_CONSENTIMENTO)).toBe('aceitar');
    expect(daMeta().length).toBe(1);
    const fila = (janela().fbq as unknown as { queue: unknown[][] }).queue;
    expect(fila).toContainEqual(['init', '123456789012345']);
    expect(fila).toContainEqual(['track', 'CompleteRegistration', { fonte: 'meta', campanha: 'lancamento' }]);
    expect(el.querySelector('[data-aviso-cookies]')).toBeNull();
  });

  it('Recusar esconde o aviso, nunca carrega a Meta e a escolha vale nas próximas visitas', () => {
    const medicao = preparar();
    medicao.configurar(PIXEL);
    const { f, el } = abrirCadastro();
    el.querySelector<HTMLButtonElement>('[data-recusar-cookies]')!.click();
    f.detectChanges();
    medicao.registrar('cadastro_criado');
    expect(daMeta().length).toBe(0);
    expect(janela().fbq).toBeUndefined();
    expect(localStorage.getItem(CHAVE_DO_CONSENTIMENTO)).toBe('recusar');
    expect(el.querySelector('[data-aviso-cookies]')).toBeNull();
  });

  it('com o Aceitar guardado de antes, carrega o pixel ao receber a config e mede email_confirmado como evento próprio', () => {
    localStorage.setItem(CHAVE_DO_CONSENTIMENTO, 'aceitar');
    const medicao = preparar();
    medicao.configurar(PIXEL);
    expect(medicao.avisoVisivel()).toBe(false);
    expect(daMeta().length).toBe(1);
    medicao.registrar('email_confirmado');
    const fila = (janela().fbq as unknown as { queue: unknown[][] }).queue;
    expect(fila).toContainEqual(['trackCustom', 'email_confirmado', { fonte: 'desconhecida' }]);
  });

  it('Umami e pixel ligados: o Umami mede sem consentimento, o pixel espera o Aceitar', async () => {
    const medicao = preparar('?utm_source=meta');
    medicao.configurar({ ...UMAMI, ...PIXEL });
    medicao.registrar('cadastro_criado');
    const track = await carregarUmami();
    expect(track).toHaveBeenCalledTimes(1);
    expect(daMeta().length).toBe(0);
  });
});

describe('CAM.4 origem do acesso', () => {
  it('fonte: utm_source; sem ela fbclid = meta, gclid = google, ref ou direto; meio, campanha e botão só se vierem', () => {
    expect(origemDaBusca('?utm_source=newsletter&utm_medium=email&utm_campaign=abril&origem=rodape')).toEqual({ fonte: 'newsletter', meio: 'email', campanha: 'abril', local: 'rodape' });
    expect(origemDaBusca('?fbclid=AAA')).toEqual({ fonte: 'meta' });
    expect(origemDaBusca('?gclid=BBB')).toEqual({ fonte: 'google' });
    expect(origemDaBusca('?ref=exemplo.com.br')).toEqual({ fonte: 'exemplo.com.br' });
    expect(origemDaBusca('')).toEqual({ fonte: 'direto' });
    expect(origemDaBusca('?nicho=estetica')).toEqual({ fonte: 'direto' });
  });

  it('descarta o que parece dado pessoal ou é longo demais: e-mail, telefone com sinais e valor de mais de 60 caracteres', () => {
    expect(valorSeguro('ana@clinica.com.br')).toBeNull();
    expect(valorSeguro('(42) 99999-9999')).toBeNull();
    expect(valorSeguro('a'.repeat(200))).toBe('a'.repeat(60));
    expect(valorSeguro('   ')).toBeNull();
    // telefone: 7 ou mais dígitos, com ou sem separadores
    for (const tel of ['42999999999', '42 99999-9999', '+55 42 9 9999-9999', '(42) 9999.9999', '1234567']) expect(valorSeguro(tel)).toBeNull();
    // campanha normal passa
    for (const ok of ['black-friday-2026', 'promo_12', 'lancamento', 'abril 2026']) expect(valorSeguro(ok)).toBe(ok);
    expect(origemDaBusca('?utm_source=42999999999&utm_campaign=promo_12')).toEqual({ fonte: 'direto', campanha: 'promo_12' });
    expect(origemDaBusca('?utm_source=ana@clinica.com.br&utm_medium=<script>')).toEqual({ fonte: 'direto' });
  });
});

describe('CAM.5 origem preservada até a confirmação do e-mail', () => {
  it('o cadastro guarda só os campos da origem (sem e-mail, nome ou clique) e a confirmação a usa e a apaga', async () => {
    const medicao = preparar('?utm_source=instagram&utm_campaign=lancamento&gclid=Z9');
    medicao.configurar(UMAMI);
    const { el } = abrirCadastro();
    preencherEEnviar(el);
    http.expectOne('/api/conta/cadastro').flush({ ok: true }, { status: 202, statusText: 'Accepted' });
    const guardado = localStorage.getItem(CHAVE_DA_ORIGEM)!;
    expect(JSON.parse(guardado).origem).toEqual({ fonte: 'instagram', campanha: 'lancamento' });
    expect(guardado).not.toMatch(/ana@|clinica|Z9|Ana/);
    const track = await carregarUmami();
    // outra aba, outra URL (o link do e-mail): a origem vem do que foi guardado
    history.replaceState(null, '', '/admin/conta/verificar');
    medicao.registrar('email_confirmado');
    await Promise.resolve();
    await Promise.resolve();
    expect(track).toHaveBeenLastCalledWith('email_confirmado', { fonte: 'instagram', campanha: 'lancamento' });
    expect(localStorage.getItem(CHAVE_DA_ORIGEM)).toBeNull();
  });

  it('a origem guardada vale 7 dias; depois, ou sem ela, a confirmação diz desconhecida', async () => {
    vi.useFakeTimers();
    const medicao = preparar('?utm_source=instagram');
    medicao.configurar(UMAMI);
    medicao.registrar('cadastro_criado');
    expect(localStorage.getItem(CHAVE_DA_ORIGEM)).not.toBeNull();
    vi.setSystemTime(Date.now() + 8 * 24 * 60 * 60 * 1000);
    const track = vi.fn();
    janela().umami = { track };
    doUmami().forEach((s) => s.dispatchEvent(new Event('load')));
    medicao.registrar('email_confirmado');
    await vi.advanceTimersByTimeAsync(0);
    vi.useRealTimers();
    expect(track).toHaveBeenLastCalledWith('email_confirmado', { fonte: 'desconhecida' });
  });

  it('um valor adulterado no armazenamento não passa: só campos conhecidos e valores seguros', async () => {
    localStorage.setItem(CHAVE_DA_ORIGEM, JSON.stringify({ origem: { fonte: 'meta', email: 'ana@clinica.com.br', campanha: 'x@y.com' }, em: Date.now() }));
    const medicao = preparar();
    medicao.configurar(UMAMI);
    medicao.registrar('email_confirmado');
    const track = await carregarUmami();
    expect(track).toHaveBeenCalledWith('email_confirmado', { fonte: 'meta' });
  });
});

describe('CAM.6 telas: cadastro e confirmação de e-mail', () => {
  it('a tela de confirmação mede email_confirmado ao confirmar, e só então', async () => {
    localStorage.setItem(CHAVE_DA_ORIGEM, JSON.stringify({ origem: { fonte: 'meta', meio: 'cpc' }, em: Date.now() }));
    history.replaceState(null, '', '/admin/conta/verificar#t=' + 'A'.repeat(43));
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(withInterceptors([authInterceptor])), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    const medicao = TestBed.inject(MedicaoService);
    medicao.configurar(UMAMI);
    vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
    const f = TestBed.createComponent(VerificarPage);
    f.detectChanges();
    http.expectOne('/api/conta/termos').flush(TERMOS);
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    expect(doUmami().length).toBe(0);
    for (const id of ['senha', 'confirmar']) {
      const c = el.querySelector<HTMLInputElement>('#' + id)!;
      c.value = 'senha-de-quem-abriu-1';
      c.dispatchEvent(new Event('input'));
    }
    const caixa = el.querySelector<HTMLInputElement>('input[type=checkbox]')!;
    caixa.checked = true;
    caixa.dispatchEvent(new Event('change'));
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    // senha recusada: nada medido
    http.expectOne('/api/conta/verificar').flush({}, { status: 422, statusText: 'Unprocessable' });
    expect(doUmami().length).toBe(0);
    f.detectChanges();
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    http.expectOne('/api/conta/verificar').flush({ token: 'tok', expira_em: new Date(Date.now() + 3_600_000).toISOString() });
    http.match('/api/eu').forEach((p) => p.flush({}));
    const track = await carregarUmami();
    expect(track).toHaveBeenCalledWith('email_confirmado', { fonte: 'meta', meio: 'cpc' });
  });

  it('a tela de confirmação mostra o aviso de cookies com o pixel ligado e sem escolha (o texto leva à Política)', () => {
    history.replaceState(null, '', '/admin/conta/verificar#t=' + 'A'.repeat(43));
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(withInterceptors([authInterceptor])), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    TestBed.inject(MedicaoService).configurar(PIXEL);
    const f = TestBed.createComponent(VerificarPage);
    f.detectChanges();
    http.expectOne('/api/conta/termos').flush(TERMOS);
    f.detectChanges();
    const aviso = (f.nativeElement as HTMLElement).querySelector('[data-aviso-cookies]');
    expect(aviso).not.toBeNull();
    expect(texto(aviso)).toContain('pixel da Meta');
    expect(aviso!.querySelector('a')!.getAttribute('href')).toBe('/termos/privacidade');
  });
});

describe('CAM.4 a barra de endereço sai sem a origem', () => {
  it('ao abrir o cadastro, utm_*, fbclid, gclid, origem e ref somem da URL (sem recarregar); o resto da query fica e a origem segue valendo no evento', async () => {
    const medicao = preparar('?nicho=estetica&utm_source=meta&utm_campaign=lancamento&fbclid=ABC&gclid=DEF&origem=hero&ref=exemplo.com.br');
    medicao.configurar(UMAMI);
    abrirCadastro();
    expect(location.search).toBe('?nicho=estetica');
    expect(location.pathname).toBe('/admin/cadastro');
    medicao.registrar('cadastro_criado');
    const track = await carregarUmami();
    expect(track).toHaveBeenCalledWith('cadastro_criado', { fonte: 'meta', campanha: 'lancamento', local: 'hero' });
    expect(location.href).not.toMatch(/fbclid|gclid|utm_|origem=|ref=/);
  });

  it('sem parâmetro de origem a URL fica como estava', () => {
    preparar('?nicho=estetica#x');
    abrirCadastro();
    expect(location.search + location.hash).toBe('?nicho=estetica#x');
  });
});

describe('Termos: quem aceitou a versão anterior não fica pendente se a vigente não exige novo aceite', () => {
  it('privacidade v3 sem novo aceite: aceito para quem aceitou a v2; pendente para quem nunca aceitou; pendente se exige', () => {
    localStorage.setItem('assistente.token', 'tok');
    localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(withInterceptors([authInterceptor])), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    const f = TestBed.createComponent(TermosPage);
    f.detectChanges();
    http.expectOne('/api/conta/termos').flush([
      { documento: 'privacidade', titulo: 'Política de privacidade', versao: '3', sha256: 'c'.repeat(64), exige_novo_aceite: false },
      { documento: 'termos-de-uso', titulo: 'Termos de uso', versao: '3', sha256: 'd'.repeat(64), exige_novo_aceite: true },
      { documento: 'termo-do-teste', titulo: 'Termo do teste', versao: '2', sha256: 'e'.repeat(64), exige_novo_aceite: false },
    ]);
    http.expectOne('/api/conta/aceites').flush([
      { documento: 'privacidade', versao: '2', aceito_em: '2026-12-01T10:00:00Z', origem: 'painel' },
      { documento: 'termos-de-uso', versao: '2', aceito_em: '2026-12-01T10:00:00Z', origem: 'painel' },
    ]);
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    const linha = (d: string) => el.querySelector(`[data-documento="${d}"]`)!;
    expect(linha('privacidade').querySelector('[data-aceito]')).not.toBeNull();
    expect(linha('privacidade').querySelector('[data-pendente]')).toBeNull();
    expect(linha('termos-de-uso').querySelector('[data-pendente]')).not.toBeNull();
    expect(linha('termo-do-teste').querySelector('[data-pendente]')).not.toBeNull();
    localStorage.clear();
  });
});
