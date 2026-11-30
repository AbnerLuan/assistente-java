// Spec G2: Configurar a IA por etapas (CAG2.1 a CAG2.6). Componente real, API simulada, dados sintéticos.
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

@Component({ template: '' })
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

describe('Configurar a IA por etapas (spec G2)', () => {
  it('CAG2.1 (alterada pela U5/U3): nunca salvou: os quatro passos aparecem como indicador de passos, não como abas; só os passos feitos clicam; não há "Passo N de M"', async () => {
    preparar(true);
    const { el, fixture } = await abrir();
    expect(Array.from(el.querySelectorAll('[data-etapa]')).map((a) => texto(a).replace(/\(.*?\)/g, '').replace(/^\d\s*/, '').trim())).toEqual([
      'Como responde',
      'O que a IA sabe',
      'Horário',
      'Mensagens',
    ]);
    expect(el.querySelector('[role="tab"]')).toBeNull();
    expect(el.querySelector('[role="tablist"]')).toBeNull();
    expect(el.querySelectorAll('[data-etapa] button').length).toBe(0);
    expect(texto(el)).not.toContain('Passo 1 de 4');
    expect(el.querySelector('[data-salvar]')).toBeNull();
    await clicar(fixture, el.querySelector('[data-continuar]'));
    await clicar(fixture, el.querySelector('[data-continuar]'));
    expect(aba(el, 'horario').getAttribute('aria-current')).toBe('step');
    expect(aba(el, 'mensagens').getAttribute('aria-current')).toBeNull();
    await clicar(fixture, aba(el, 'como').querySelector('button'));
    expect(el.querySelector('[data-passo="como"]')).not.toBeNull();
    await clicar(fixture, el.querySelector('[data-continuar]'));
    await clicar(fixture, el.querySelector('[data-continuar]'));
    await clicar(fixture, el.querySelector('[data-continuar]'));
    expect(el.querySelector('[data-salvar]')).not.toBeNull();
    fixture.destroy();
  });

  it('CAG2.2: já salva: "Horário" abre direto, Salvar grava só o horário e o fuso e mostra "Salvo."', async () => {
    preparar(false);
    const { el, fixture } = await abrir();
    expect(el.querySelector('[data-passo-atual]')).toBeNull();
    expect(aba(el, 'mensagens').disabled).toBe(false);
    await clicar(fixture, aba(el, 'horario'));
    expect(el.querySelector('[data-passo="horario"]')).not.toBeNull();
    await clicar(fixture, el.querySelector('[data-dia="ter"] input[type="checkbox"]'));
    await clicar(fixture, el.querySelector('[data-salvar]'));
    const put = http.expectOne('/api/cliente/atendimento/7');
    expect(put.request.method).toBe('PUT');
    expect(Object.keys(put.request.body as object).sort()).toEqual(['fuso', 'horario']);
    put.flush({ ...CONFIG, horario: { seg: [['08:00', '12:00']], ter: [['08:00', '18:00']] } });
    await estabilizar(fixture);
    expect(texto(el.querySelector('[data-salvo]'))).toBe('Salvo.');
    http.match('/api/cliente/painel').forEach((r) => r.flush(painel(false)));
    await clicar(fixture, aba(el, 'sabe'));
    expect((el.querySelector('#cfg-instrucoes') as HTMLTextAreaElement).value).toBe('Fale com carinho');
    fixture.destroy();
  });

  it('CAG2.3: alterar e trocar de etapa pergunta; "Descartar" volta ao valor salvo e troca', async () => {
    preparar(false);
    const { el, fixture } = await abrir();
    await clicar(fixture, aba(el, 'sabe'));
    digitar(el, '#cfg-instrucoes', 'Outro texto');
    await estabilizar(fixture);
    await clicar(fixture, aba(el, 'horario'));
    expect(texto(el.querySelector('[data-troca]'))).toContain('Você tem alterações não salvas nesta etapa.');
    expect(el.querySelector('[data-passo="sabe"]')).not.toBeNull();
    await clicar(fixture, el.querySelector('[data-troca-descartar]'));
    expect(el.querySelector('[data-troca]')).toBeNull();
    expect(el.querySelector('[data-passo="horario"]')).not.toBeNull();
    await clicar(fixture, aba(el, 'sabe'));
    expect((el.querySelector('#cfg-instrucoes') as HTMLTextAreaElement).value).toBe('Fale com carinho');
    fixture.destroy();
  });

  it('CAG2.3: "Salvar" na pergunta grava a etapa e então troca; "Descartar alterações" restaura a etapa', async () => {
    preparar(false);
    const { el, fixture } = await abrir();
    await clicar(fixture, aba(el, 'sabe'));
    digitar(el, '#cfg-instrucoes', 'Outro texto');
    await clicar(fixture, aba(el, 'mensagens'));
    await clicar(fixture, el.querySelector('[data-troca-salvar]'));
    http.expectOne('/api/cliente/atendimento/7').flush({ ...CONFIG, instrucoes: 'Outro texto' });
    await estabilizar(fixture);
    expect(el.querySelector('[data-passo="mensagens"]')).not.toBeNull();
    http.match('/api/cliente/painel');
    await clicar(fixture, aba(el, 'sabe'));
    expect((el.querySelector('#cfg-instrucoes') as HTMLTextAreaElement).value).toBe('Outro texto');
    digitar(el, '#cfg-instrucoes', 'Rascunho');
    await estabilizar(fixture);
    await clicar(fixture, el.querySelector('[data-descartar]'));
    expect((el.querySelector('#cfg-instrucoes') as HTMLTextAreaElement).value).toBe('Outro texto');
    fixture.destroy();
  });

  it('com alteração não salva a página avisa ao sair (guarda e fechamento da aba)', async () => {
    preparar(false);
    const { el, fixture } = await abrir();
    expect(fixture.componentInstance.alteracoesPendentes()).toBe(false);
    await clicar(fixture, aba(el, 'sabe'));
    digitar(el, '#cfg-instrucoes', 'Outro texto');
    await estabilizar(fixture);
    expect(fixture.componentInstance.alteracoesPendentes()).toBe(true);
    const evento = new Event('beforeunload', { cancelable: true });
    window.dispatchEvent(evento);
    expect(evento.defaultPrevented).toBe(true);
    fixture.destroy();
  });

  it('CAG2.4: ?etapa=horario e ?passo=3 abrem o Horário; nome ou passo inválido abre a primeira', async () => {
    for (const consulta of ['etapa=horario', 'passo=3']) {
      preparar(false);
      await TestBed.inject(Router).navigateByUrl(`/cliente/configurar?${consulta}`);
      const { el, fixture } = await abrir();
      expect(el.querySelector('[data-passo="horario"]')).not.toBeNull();
      fixture.destroy();
      TestBed.resetTestingModule();
    }
    preparar(false);
    await TestBed.inject(Router).navigateByUrl('/cliente/configurar?etapa=inexistente');
    const { el, fixture } = await abrir();
    expect(el.querySelector('[data-passo="como"]')).not.toBeNull();
    fixture.destroy();
  });

  it('CAG2.5: o Horário mostra "Fuso: Horário de Brasília. Alterar"; o seletor só abre ao clicar', async () => {
    preparar(false);
    const { el, fixture } = await abrir();
    await clicar(fixture, aba(el, 'horario'));
    expect(texto(el.querySelector('[data-fuso-resumo]'))).toBe('Fuso: Horário de Brasília. Alterar');
    expect(el.querySelector('#cfg-fuso')).toBeNull();
    await clicar(fixture, el.querySelector('[data-fuso-alterar]'));
    expect(el.querySelector('#cfg-fuso')).not.toBeNull();
    fixture.destroy();
  });

  it('CAG2.5: um fuso diferente gravado aparece com o nome dele', async () => {
    preparar(false);
    const { el, fixture } = await abrir({ ...CONFIG, fuso: 'America/Manaus' });
    await clicar(fixture, aba(el, 'horario'));
    expect(texto(el.querySelector('[data-fuso-resumo]'))).toBe('Fuso: Manaus (Amazonas). Alterar');
    fixture.destroy();
  });

  it('CAG2.6: as abas rolam dentro da faixa (sem quebra de texto, alvo de 44 px) e a página não rola', async () => {
    preparar(false);
    const { el, fixture } = await abrir();
    document.body.appendChild(el);
    el.style.width = '360px';
    el.style.display = 'block';
    const faixa = el.querySelector('[data-abas]') as HTMLElement;
    // a rolagem horizontal da faixa vem do .otz-abas (estilo global, que o teste não carrega)
    expect(faixa.classList.contains('otz-abas')).toBe(true);
    expect(getComputedStyle(faixa).maxWidth).toBe('100%');
    expect(getComputedStyle(aba(el, 'como')).whiteSpace).toBe('nowrap');
    expect(getComputedStyle(aba(el, 'como')).flexShrink).toBe('0');
    expect(getComputedStyle(aba(el, 'como')).minHeight).not.toBe('0px');
    expect(document.documentElement.scrollWidth).toBeLessThanOrEqual(document.documentElement.clientWidth);
    el.remove();
    fixture.destroy();
  });
});
