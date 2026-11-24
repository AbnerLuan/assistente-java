// QA: aba Resumo da memória. Ataque: vazio, só espaços, limite de 8000 code points (emoji conta 1),
// HTML como texto, erros da API na tela, 401, apagar com confirmação e cancelamento, jid com @ e
// hífen codificado na URL, alterações pendentes.
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { provideSpartanHlm } from '@spartan-ng/helm/utils';
import { authInterceptor } from '../../core/auth.interceptor';
import { Avisos } from '../../shared/avisos';
import { ResumoTab } from './resumo.tab';

// Spec 24b: os diálogos são <dialog> nativos (Confirmacao e JanelaModal). O jsdom não
// implementa showModal/close: substituídos no protótipo em cada teste e restaurados depois.
const dialogoOriginal = {
  showModal: Object.getOwnPropertyDescriptor(HTMLDialogElement.prototype, 'showModal'),
  close: Object.getOwnPropertyDescriptor(HTMLDialogElement.prototype, 'close'),
};
beforeEach(() => {
  Object.defineProperty(HTMLDialogElement.prototype, 'showModal', {
    configurable: true,
    writable: true,
    value(this: HTMLDialogElement) {
      this.setAttribute('open', '');
    },
  });
  Object.defineProperty(HTMLDialogElement.prototype, 'close', {
    configurable: true,
    writable: true,
    value(this: HTMLDialogElement) {
      this.removeAttribute('open');
    },
  });
});
afterEach(() => {
  document.querySelectorAll('app-dialogo-confirmacao, app-janela-modal').forEach((d) => d.remove());
  const proto = HTMLDialogElement.prototype as unknown as Record<string, unknown>;
  for (const nome of ['showModal', 'close'] as const) {
    const original = dialogoOriginal[nome];
    if (original) Object.defineProperty(HTMLDialogElement.prototype, nome, original);
    else delete proto[nome];
  }
});

@Component({ template: 'fora' })
class Fora {}

const GRUPO = '5511999990000-1600000000@g.us';
// A aba recebe o conversa.id; o jid com @ e hífen não entra mais na URL.
const GRUPO_ID = 7;
const URL_RESUMO = `/api/conversas/${GRUPO_ID}/resumo`;

function texto(el: Element | null | undefined): string {
  return (el?.textContent ?? '').replace(/\s+/g, ' ').trim();
}

describe('QA: aba Resumo', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    localStorage.clear();
    localStorage.setItem('assistente.token', 'tok');
    localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
    TestBed.configureTestingModule({
      providers: [
        provideRouter([{ path: 'login', component: Fora }]),
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
        provideSpartanHlm(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    document.querySelectorAll('.cdk-overlay-container').forEach((c) => (c.innerHTML = ''));
    localStorage.clear();
  });

  async function estabilizar(f: ComponentFixture<ResumoTab>): Promise<void> {
    for (let i = 0; i < 4; i++) {
      f.detectChanges();
      await f.whenStable();
      await new Promise((r) => setTimeout(r, 0));
    }
    f.detectChanges();
  }

  async function abrir(resumo: string, atualizado: string | null = null): Promise<ComponentFixture<ResumoTab>> {
    const f = TestBed.createComponent(ResumoTab);
    f.componentRef.setInput('id', GRUPO_ID);
    await estabilizar(f);
    const r = http.expectOne(URL_RESUMO);
    expect(r.request.method).toBe('GET');
    r.flush({ jid: GRUPO, resumo, atualizado_em: atualizado });
    await estabilizar(f);
    return f;
  }

  function botao(onde: ParentNode, rotulo: string): HTMLButtonElement | undefined {
    return Array.from(onde.querySelectorAll<HTMLButtonElement>('button')).find((b) => texto(b) === rotulo);
  }

  function area(f: ComponentFixture<ResumoTab>): HTMLTextAreaElement {
    return f.nativeElement.querySelector('#resumo-texto');
  }

  async function digitar(f: ComponentFixture<ResumoTab>, valor: string): Promise<void> {
    area(f).value = valor;
    area(f).dispatchEvent(new Event('input'));
    await estabilizar(f);
  }

  function ultimoAviso(): string | undefined {
    return TestBed.inject(Avisos).lista().at(-1)?.mensagem;
  }

  it('sem resumo: estado vazio com ação de escrever', async () => {
    const f = await abrir('');
    expect(texto(f.nativeElement)).toContain('Ainda não há resumo');
    expect(botao(f.nativeElement, 'Escrever resumo')).toBeDefined();
    expect(botao(f.nativeElement, 'Apagar')).toBeUndefined();
  });

  it('com resumo: mostra como texto (HTML não vira elemento) e a data', async () => {
    const f = await abrir('<b>negrito</b> <script>x</script> שלום 🎉', '2026-10-12T09:05:00');
    const el = f.nativeElement as HTMLElement;
    expect(el.querySelector('article b, article script')).toBeNull();
    expect(texto(el.querySelector('article'))).toBe('<b>negrito</b> <script>x</script> שלום 🎉');
    expect(texto(el)).toContain('Atualizado em 12/10/2026 09:05');
  });

  it('salvar só espaços: erro na tela e nenhum PUT', async () => {
    const f = await abrir('');
    botao(f.nativeElement, 'Escrever resumo')!.click();
    await estabilizar(f);
    await digitar(f, '   \n\t  ');
    botao(f.nativeElement, 'Salvar')!.click();
    await estabilizar(f);
    http.expectNone((r) => r.method === 'PUT');
    expect(f.nativeElement.querySelector('#erro-resumo')).not.toBeNull();
  });

  it('8000 emojis cabem; 8001 caracteres não', async () => {
    const f = await abrir('');
    botao(f.nativeElement, 'Escrever resumo')!.click();
    await estabilizar(f);
    await digitar(f, 'a'.repeat(8001));
    botao(f.nativeElement, 'Salvar')!.click();
    await estabilizar(f);
    http.expectNone((r) => r.method === 'PUT');
    expect(texto(f.nativeElement.querySelector('#erro-resumo'))).toContain('8.000');
    await digitar(f, '  ' + '😀'.repeat(8000) + '  ');
    botao(f.nativeElement, 'Salvar')!.click();
    await estabilizar(f);
    const put = http.expectOne((r) => r.method === 'PUT');
    expect(put.request.url).toBe(URL_RESUMO);
  });

  it('salvar com sucesso volta à leitura com o texto devolvido', async () => {
    const f = await abrir('antigo');
    botao(f.nativeElement, 'Editar')!.click();
    await estabilizar(f);
    expect(area(f).value).toBe('antigo');
    await digitar(f, '  novo  ');
    expect(f.componentInstance.alteracoesPendentes()).toBe(true);
    botao(f.nativeElement, 'Salvar')!.click();
    await estabilizar(f);
    const put = http.expectOne((r) => r.method === 'PUT');
    expect(put.request.url).toBe(URL_RESUMO);
    expect(put.request.body).toEqual({ resumo: '  novo  ' });
    put.flush({ jid: GRUPO, resumo: 'novo', atualizado_em: '2026-10-12T10:00:00' });
    await estabilizar(f);
    expect(area(f)).toBeNull();
    expect(texto(f.nativeElement.querySelector('article'))).toBe('novo');
    expect(ultimoAviso()).toBe('Resumo salvo.');
    expect(f.componentInstance.alteracoesPendentes()).toBe(false);
  });

  it('salvar com 422: continua editando com o texto e mostra o erro', async () => {
    const f = await abrir('antigo');
    botao(f.nativeElement, 'Editar')!.click();
    await estabilizar(f);
    await digitar(f, 'meu texto');
    botao(f.nativeElement, 'Salvar')!.click();
    await estabilizar(f);
    http
      .expectOne((r) => r.method === 'PUT')
      .flush({ detail: [{ loc: ['body', 'resumo'], msg: 'String should have at most 8000 characters' }] },
        { status: 422, statusText: 'x' });
    await estabilizar(f);
    expect(area(f).value).toBe('meu texto');
    expect(ultimoAviso()).toContain('resumo: String should have at most 8000 characters');
    expect(botao(f.nativeElement, 'Salvar')!.disabled).toBe(false);
  });

  it('cancelar descarta sem PUT', async () => {
    const f = await abrir('antigo');
    botao(f.nativeElement, 'Editar')!.click();
    await estabilizar(f);
    await digitar(f, 'outro');
    botao(f.nativeElement, 'Cancelar')!.click();
    await estabilizar(f);
    http.expectNone((r) => r.method === 'PUT');
    expect(texto(f.nativeElement.querySelector('article'))).toBe('antigo');
  });

  it('apagar pede confirmação; Cancelar não manda DELETE', async () => {
    const f = await abrir('antigo');
    botao(f.nativeElement, 'Apagar')!.click();
    await estabilizar(f);
    const dialogo = document.querySelector('[role="alertdialog"]')!;
    expect(dialogo).not.toBeNull();
    botao(dialogo, 'Cancelar')!.click();
    await estabilizar(f);
    http.expectNone((r) => r.method === 'DELETE');
    expect(texto(f.nativeElement.querySelector('article'))).toBe('antigo');
  });

  it('apagar confirmado: DELETE no id da conversa e volta ao estado vazio', async () => {
    const f = await abrir('antigo');
    botao(f.nativeElement, 'Apagar')!.click();
    await estabilizar(f);
    botao(document.querySelector('[role="alertdialog"]')!, 'Apagar resumo')!.click();
    await estabilizar(f);
    const del = http.expectOne((r) => r.method === 'DELETE');
    expect(del.request.url).toBe(URL_RESUMO);
    del.flush(null, { status: 204, statusText: 'No Content' });
    await estabilizar(f);
    expect(texto(f.nativeElement)).toContain('Ainda não há resumo');
    expect(ultimoAviso()).toBe('Resumo apagado.');
  });

  it('apagar com 500: mostra o erro e mantém o resumo', async () => {
    const f = await abrir('antigo');
    botao(f.nativeElement, 'Apagar')!.click();
    await estabilizar(f);
    botao(document.querySelector('[role="alertdialog"]')!, 'Apagar resumo')!.click();
    await estabilizar(f);
    http.expectOne((r) => r.method === 'DELETE').flush({ detail: 'falhou' }, { status: 500, statusText: 'x' });
    await estabilizar(f);
    expect(texto(f.nativeElement.querySelector('article'))).toBe('antigo');
    expect(ultimoAviso()).toBe('falhou');
    expect(botao(f.nativeElement, 'Apagar')!.disabled).toBe(false);
  });

  it('erro ao carregar: alerta com Tentar de novo que refaz o GET', async () => {
    const f = TestBed.createComponent(ResumoTab);
    f.componentRef.setInput('id', GRUPO_ID);
    await estabilizar(f);
    http.expectOne(URL_RESUMO).flush({ detail: 'Conversa não encontrada' }, { status: 404, statusText: 'x' });
    await estabilizar(f);
    const alerta = f.nativeElement.querySelector('[role="alert"]');
    expect(texto(alerta)).toContain('Conversa não encontrada');
    botao(alerta, 'Tentar de novo')!.click();
    await estabilizar(f);
    http.expectOne(URL_RESUMO).flush({ jid: GRUPO, resumo: 'voltou', atualizado_em: null });
    await estabilizar(f);
    expect(texto(f.nativeElement.querySelector('article'))).toBe('voltou');
  });

  it('401 ao carregar: limpa o token e vai para /login', async () => {
    const f = TestBed.createComponent(ResumoTab);
    f.componentRef.setInput('id', GRUPO_ID);
    await estabilizar(f);
    http.expectOne(URL_RESUMO).flush({ detail: 'Token expirado' }, { status: 401, statusText: 'x' });
    await estabilizar(f);
    expect(localStorage.getItem('assistente.token')).toBeNull();
    expect(TestBed.inject(Router).url).toBe('/login?motivo=sessao&volta=%2F');
  });

  it('resumo devolvido como null pela API não quebra a tela', async () => {
    const f = TestBed.createComponent(ResumoTab);
    f.componentRef.setInput('id', GRUPO_ID);
    await estabilizar(f);
    http.expectOne(URL_RESUMO).flush({ jid: GRUPO, resumo: null, atualizado_em: null });
    await estabilizar(f);
    expect(texto(f.nativeElement)).toContain('Ainda não há resumo');
  });
});
