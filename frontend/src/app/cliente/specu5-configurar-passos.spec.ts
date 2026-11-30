// Spec U5, U3 (CAU5.1.x, CAU5.3.x): indicador de passos da primeira configuração. Componente real, API simulada, dados sintéticos.
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Numero } from '../core/api';
import { estabilizar, texto } from '../test/spec40';
import { ConfigurarPage } from './configurar.page';
import { AtendimentoDoCliente } from './configurar.service';
import { PAINEL_DE_OPERACAO, PainelDoCliente, PainelDoClienteService } from './painel-do-cliente.service';

@Component({ selector: 'app-vazio-u5', template: '' })
class Vazio {}

const NUMERO: Numero = {
  id: 7,
  instancia: 'atend-g2-1',
  apelido: 'WhatsApp do negócio',
  telefone: '5500000000007',
  status: 'conectado',
  status_em: '2026-10-15T10:00:00',
  principal: false,
  ativo: true,
  destino_padrao: null,
  conversas: 0,
};

const CONFIG: AtendimentoDoCliente = {
  como_responde: 'ia_primeiro',
  instrucoes: 'Fale com carinho',
  informacoes: 'Limpeza de pele R$ 150',
  horario: { seg: [['08:00', '12:00']] },
  fuso: 'America/Sao_Paulo',
  mensagem_ao_passar: 'Já chamo a equipe',
  avisar_sem_resposta_min: 15,
};

function painel(guiado: boolean): PainelDoCliente {
  return {
    ...PAINEL_DE_OPERACAO,
    modo: 'cliente',
    cliente: { nome: 'Negócio Exemplo', nome_exibicao: null, tem_logo: false },
    responsavel: true,
    menu: ['inicio', 'configurar', 'whatsapp'],
    primeiros_passos: [{ passo: 'instrucoes', feito: !guiado }],
  };
}

let http: HttpTestingController;

function preparar(guiado: boolean): void {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [provideRouter([{ path: '**', component: Vazio }]), provideHttpClient(), provideHttpClientTesting()],
  });
  http = TestBed.inject(HttpTestingController);
  TestBed.inject(PainelDoClienteService).painel.set(painel(guiado));
}

async function abrir(config: AtendimentoDoCliente = CONFIG): Promise<{ el: HTMLElement; fixture: ComponentFixture<ConfigurarPage> }> {
  const fixture = TestBed.createComponent(ConfigurarPage);
  fixture.detectChanges();
  await estabilizar(fixture, 2);
  http.expectOne('/api/numeros').flush([NUMERO]);
  await estabilizar(fixture, 2);
  http.expectOne('/api/cliente/atendimento/7').flush(config);
  await estabilizar(fixture);
  return { el: fixture.nativeElement as HTMLElement, fixture };
}

const aba = (el: HTMLElement, nome: string): HTMLButtonElement => el.querySelector(`[data-etapa="${nome}"]`) as HTMLButtonElement;

async function clicar(fixture: ComponentFixture<ConfigurarPage>, alvo: Element | null): Promise<void> {
  (alvo as HTMLElement).click();
  await estabilizar(fixture);
}

function digitar(el: HTMLElement, seletor: string, valor: string): void {
  const campo = el.querySelector(seletor) as HTMLInputElement | HTMLTextAreaElement;
  campo.value = valor;
  campo.dispatchEvent(new Event('input', { bubbles: true }));
}

afterEach(() => localStorage.clear());


const itens = (el: HTMLElement): HTMLElement[] => Array.from(el.querySelectorAll<HTMLElement>('[data-passos] > li'));

describe('Configurar a IA: indicador de passos da primeira configuração (spec U5, U3)', () => {
  it('CAU5.3.1: o guiado é uma lista ordenada de passos com número e nome, sem papel de aba; só o atual tem aria-current="step"', async () => {
    preparar(true);
    const { el, fixture } = await abrir();
    const lista = el.querySelector('[data-passos]') as HTMLElement;
    expect(lista.tagName).toBe('OL');
    expect(lista.getAttribute('aria-label')).toBe('Passos da primeira configuração');
    expect(itens(el).length).toBe(4);
    expect(itens(el).map((i) => i.querySelector('.cliente-etapas__numero')?.textContent?.trim())).toEqual(['1', '2', '3', '4']);
    expect(el.querySelector('[role="tab"], [role="tablist"], .otz-abas')).toBeNull();
    const atuais = itens(el).filter((i) => i.getAttribute('aria-current') === 'step');
    expect(atuais.length).toBe(1);
    expect(atuais[0].getAttribute('data-etapa')).toBe('como');
    await clicar(fixture, el.querySelector('[data-continuar]'));
    expect(itens(el).filter((i) => i.getAttribute('aria-current') === 'step').map((i) => i.getAttribute('data-etapa'))).toEqual(['sabe']);
    fixture.destroy();
  });

  it('CAU5.3.2: passo futuro não é botão e clicar nele não faz nada nem rola; o feito é botão e volta a ele', async () => {
    preparar(true);
    const { el, fixture } = await abrir();
    const rolou = vi.fn();
    (el.querySelector('h1') as HTMLElement).scrollIntoView = rolou;
    expect(el.querySelectorAll('[data-passos] button').length).toBe(0);
    await clicar(fixture, aba(el, 'horario'));
    await clicar(fixture, aba(el, 'horario').querySelector('.cliente-etapas__nome'));
    expect(el.querySelector('[data-passo="como"]')).not.toBeNull();
    expect(rolou).not.toHaveBeenCalled();
    await clicar(fixture, el.querySelector('[data-continuar]'));
    await clicar(fixture, el.querySelector('[data-continuar]'));
    // no passo 3: o 1 e o 2 são botões; o 3 (atual) e o 4 (futuro) não
    const botoes = Array.from(el.querySelectorAll('[data-passos] button')).map((b) => (b.closest('li') as HTMLElement).getAttribute('data-etapa'));
    expect(botoes).toEqual(['como', 'sabe']);
    await clicar(fixture, aba(el, 'mensagens'));
    expect(el.querySelector('[data-passo="horario"]')).not.toBeNull();
    await clicar(fixture, aba(el, 'sabe').querySelector('button'));
    expect(el.querySelector('[data-passo="sabe"]')).not.toBeNull();
    fixture.destroy();
  });

  it('CAU5.3.3: não há "Passo N de 4" visível; o atual traz o texto para leitor de tela', async () => {
    preparar(true);
    const { el, fixture } = await abrir();
    expect(texto(el)).not.toMatch(/Passo \d de 4/);
    const leitor = itens(el)[0].querySelector('.otz-sr-only');
    expect(texto(leitor)).toBe('(passo atual, 1 de 4)');
    expect(itens(el)[1].querySelector('.otz-sr-only')).toBeNull();
    await clicar(fixture, el.querySelector('[data-continuar]'));
    expect(texto(itens(el)[0].querySelector('.otz-sr-only'))).toBe('(feito)');
    expect(texto(itens(el)[1].querySelector('.otz-sr-only'))).toBe('(passo atual, 2 de 4)');
    fixture.destroy();
  });

  it('CAU5.1.4: avançar, voltar e clicar num passo feito levam o título ao topo da área que rola', async () => {
    preparar(true);
    const { el, fixture } = await abrir();
    const rolou = vi.fn();
    (el.querySelector('h1') as HTMLElement).scrollIntoView = rolou;
    await clicar(fixture, el.querySelector('[data-continuar]'));
    await estabilizar(fixture);
    expect(rolou).toHaveBeenCalledTimes(1);
    expect(rolou).toHaveBeenCalledWith({ block: 'start' });
    await clicar(fixture, el.querySelector('[data-voltar]'));
    await estabilizar(fixture);
    expect(rolou).toHaveBeenCalledTimes(2);
    await clicar(fixture, el.querySelector('[data-continuar]'));
    await clicar(fixture, el.querySelector('[data-continuar]'));
    await clicar(fixture, aba(el, 'sabe').querySelector('button'));
    await estabilizar(fixture);
    expect(rolou).toHaveBeenCalledTimes(5);
    fixture.destroy();
  });

  it('CAU5.1.x: a barra da etapa é a fixa ao pé, em todos os passos, no guiado e no livre; .cliente-etapas não colide com .cliente-passos', async () => {
    preparar(true);
    const { el, fixture } = await abrir();
    for (let passo = 1; passo <= 4; passo++) {
      expect(el.querySelectorAll('.cliente-acoes--fixa').length).toBe(1);
      expect(el.querySelector('.cliente-acoes--fixa [data-continuar], .cliente-acoes--fixa [data-salvar]')).not.toBeNull();
      if (passo < 4) await clicar(fixture, el.querySelector('[data-continuar]'));
    }
    expect(el.querySelector('.cliente-passos')).toBeNull();
    fixture.destroy();
  });

  it('CAU5.3.4: já salva (modo livre), as abas voltam como eram: role=tab, todas clicáveis, sem indicador de passos', async () => {
    preparar(false);
    const { el, fixture } = await abrir();
    expect(el.querySelector('[data-passos]')).toBeNull();
    const abas = Array.from(el.querySelectorAll<HTMLButtonElement>('[role="tab"]'));
    expect(abas.length).toBe(5);
    expect(abas.every((a) => !a.disabled)).toBe(true);
    await clicar(fixture, aba(el, 'mensagens'));
    expect(el.querySelector('[data-passo="mensagens"]')).not.toBeNull();
    expect(aba(el, 'mensagens').getAttribute('aria-selected')).toBe('true');
    fixture.destroy();
  });
});
