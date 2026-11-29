// Spec T, CAT.10: a seção "Cores do painel" em Minha conta. Três opções (grupo de rádios acessível, com prévia de cada paleta); só o responsável escolhe e salva; o PUT leva só o
// tema; o painel muda na hora depois de salvar; os demais veem o tema atual sem editar. API simulada.
import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { AguardandoService } from '../atendimento/aguardando.service';
import { estabilizar, texto } from '../test/spec40';
import { IdentidadeDoClienteCard, erroDoTema } from './identidade-do-cliente';
import {
  PAINEL_DE_OPERACAO,
  PainelDoCliente,
  PainelDoClienteService,
} from './painel-do-cliente.service';
import { TemaService } from './tema.service';

@Component({ template: '' })
class VazioDasCores {}

class AguardandoFalso {
  readonly total = signal<number | null>(0);
  readonly temFila = signal(false);
  readonly lista = signal([]);
  readonly acompanhar = vi.fn();
}

const PAINEL: PainelDoCliente = {
  ...PAINEL_DE_OPERACAO,
  modo: 'cliente',
  cliente: { nome: 'Clínica Exemplo', nome_exibicao: 'Aurora', tem_logo: false },
  responsavel: true,
  menu: ['inicio', 'conversas', 'conta'],
};
const DE_OUTRO_USUARIO: PainelDoCliente = { ...PAINEL, responsavel: false };

const html = () => document.documentElement;
let http: HttpTestingController;

async function abrir(painel: PainelDoCliente, temaDoCliente = 'deu-retorno') {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: '**', component: VazioDasCores }]),
      provideHttpClient(),
      provideHttpClientTesting(),
      { provide: AguardandoService, useClass: AguardandoFalso },
    ],
  });
  http = TestBed.inject(HttpTestingController);
  TestBed.inject(PainelDoClienteService).painel.set(painel);
  // o casco já abriu e leu a identidade: o tema do cliente está na tela
  const tema = TestBed.inject(TemaService);
  tema.iniciar();
  http.expectOne('/api/cliente/identidade').flush({ tema: temaDoCliente });
  const fixture = TestBed.createComponent(IdentidadeDoClienteCard);
  fixture.detectChanges();
  await estabilizar(fixture);
  return { fixture, el: fixture.nativeElement as HTMLElement };
}

const radios = (el: HTMLElement) =>
  Array.from(el.querySelectorAll<HTMLInputElement>('input[name="tema-do-painel"]'));
const escolher = (el: HTMLElement, id: string) => {
  const radio = el.querySelector(`[data-tema-opcao="${id}"]`) as HTMLInputElement;
  radio.checked = true;
  radio.dispatchEvent(new Event('change', { bubbles: true }));
};

beforeEach(() => html().removeAttribute('data-tema'));
afterEach(() => {
  html().removeAttribute('data-tema');
  localStorage.clear();
});

describe('CAT.10: "Cores do painel" em Minha conta', () => {
  it('mostra as três opções num grupo de rádios com legenda, rótulo e prévia (fundo, texto e ação)', async () => {
    const { el, fixture } = await abrir(PAINEL);
    const grupo = el.querySelector('fieldset[data-grupo-cores]') as HTMLElement;
    expect(grupo.querySelector('legend')).not.toBeNull();
    expect(grupo.getAttribute('aria-describedby')).toBe('cores-ajuda');
    expect(radios(el).map((r) => r.value)).toEqual([
      'deu-retorno',
      'deu-retorno-escuro',
      'otimiza',
    ]);
    for (const radio of radios(el)) {
      expect(radio.closest('label'), radio.value).not.toBeNull();
      const previa = radio.closest('label')!.querySelector('[data-tema-previa]') as HTMLElement;
      expect(previa.getAttribute('data-tema-previa')).toBe(radio.value);
      expect(previa.getAttribute('aria-hidden')).toBe('true');
      expect(previa.querySelector('.cliente-previa__texto')).not.toBeNull();
      expect(previa.querySelector('.cliente-previa__acao')).not.toBeNull();
    }
    expect(texto(el.querySelector('#cores-titulo'))).toBe('Cores do painel');
    fixture.destroy();
  });

  it('CAU1.4: o tema que está na tela vem marcado, não há botão "Salvar cores" e clicar no que já vale não grava', async () => {
    const { el, fixture } = await abrir(PAINEL, 'deu-retorno-escuro');
    expect(radios(el).find((r) => r.checked)?.value).toBe('deu-retorno-escuro');
    expect(el.querySelector('[data-salvar-cores]')).toBeNull();
    expect(texto(el.querySelector('[data-cores]'))).not.toContain('Salvar cores');
    escolher(el, 'deu-retorno-escuro');
    http.expectNone('/api/cliente/identidade');
    fixture.destroy();
  });

  it('CAU1.7: a paleta otimiza aparece como "Verde", sem "Otimiza" nem "visual de antes"', async () => {
    const { el, fixture } = await abrir(PAINEL);
    const cartao = el.querySelector('[data-tema-opcao="otimiza"]')!.closest('label')!;
    expect(texto(cartao)).toContain('Verde');
    expect(texto(cartao)).toContain('Outra opção de cores, em tons de verde');
    expect(texto(el.querySelector('[data-cores]'))).not.toMatch(/Otimiza|visual de antes/);
    fixture.destroy();
  });

  it('o responsável escolhe e salva: o PUT leva só o tema e o painel muda na hora', async () => {
    const { el, fixture } = await abrir(PAINEL);
    escolher(el, 'deu-retorno-escuro');
    const pedido = http.expectOne('/api/cliente/identidade');
    expect(pedido.request.method).toBe('PUT');
    expect(pedido.request.body).toEqual({ tema: 'deu-retorno-escuro' });
    pedido.flush({
      nome: 'Clínica',
      nome_exibicao: 'Aurora',
      tem_logo: false,
      tema: 'deu-retorno-escuro',
    });
    await estabilizar(fixture);
    http.expectOne('/api/cliente/painel').flush({ ...PAINEL });
    await estabilizar(fixture);
    expect(html().getAttribute('data-tema')).toBe('deu-retorno-escuro');
    expect(texto(el.querySelector('[data-salvo-cores]'))).toContain('Cores salvas');
    expect(el.querySelector('[data-erro="cores"]')).toBeNull();
    fixture.destroy();
  });

  it('um tema por vez: trocar de novo depois de salvar manda o novo valor', async () => {
    const { el, fixture } = await abrir(PAINEL);
    for (const id of ['otimiza', 'deu-retorno']) {
      escolher(el, id);
      const pedido = http.expectOne('/api/cliente/identidade');
      expect(pedido.request.body).toEqual({ tema: id });
      pedido.flush({ tema: id });
      await estabilizar(fixture);
      http.expectOne('/api/cliente/painel').flush({ ...PAINEL });
      await estabilizar(fixture);
      expect(html().getAttribute('data-tema')).toBe(id);
    }
    fixture.destroy();
  });

  it('quem não é o responsável vê o tema atual, com os rádios desligados e sem botão de salvar', async () => {
    const { el, fixture } = await abrir(DE_OUTRO_USUARIO, 'otimiza');
    expect(radios(el).find((r) => r.checked)?.value).toBe('otimiza');
    expect(radios(el).every((r) => r.disabled)).toBe(true);
    expect(el.querySelector('[data-salvar-cores]')).toBeNull();
    expect(el.querySelector('[data-so-leitura-cores]')).not.toBeNull();
    escolher(el, 'deu-retorno');
    http.expectNone('/api/cliente/identidade');
    fixture.destroy();
  });

  it('403 e 422 do servidor viram mensagem na língua da clínica e o tema da tela não muda', async () => {
    const { el, fixture } = await abrir(PAINEL);
    escolher(el, 'otimiza');
    await estabilizar(fixture);
    http
      .expectOne('/api/cliente/identidade')
      .flush({ detail: 'responsavel' }, { status: 403, statusText: 'Forbidden' });
    await estabilizar(fixture);
    expect(texto(el.querySelector('[data-erro="cores"]'))).toContain('Só o responsável');
    expect(html().getAttribute('data-tema')).toBe('deu-retorno');
    expect(radios(el).find((r) => r.checked)?.value).toBe('deu-retorno');
    fixture.destroy();
  });

  it('erroDoTema: 403, 422 e o resto', () => {
    const e = (status: number) => new HttpErrorResponse({ status });
    expect(erroDoTema(e(403))).toContain('Só o responsável');
    expect(erroDoTema(e(422))).toContain('três opções');
    expect(erroDoTema(null)).toContain('Não foi possível salvar as cores');
  });
});
