// Spec O, O7 (achados do revisor): o limite conta só os números ativos (como o servidor); IA (avançado) e Configurar a IA não misturam respostas de números diferentes e
// bloqueiam a troca com alteração não salva ou cópia em andamento; Conversas filtra por número ("Todos" por padrão).
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Numero } from '../core/api';
import { estabilizar, texto } from '../test/spec40';
import { AtendimentoService } from '../atendimento/atendimento.service';
import { ConfigurarPage } from './configurar.page';
import { ConversasPage } from './conversas.page';
import { IaAvancadaPage } from './ia-avancada.page';
import { PAINEL_DE_OPERACAO, PainelDoCliente, PainelDoClienteService } from './painel-do-cliente.service';
import { WhatsappPage } from './whatsapp.page';

@Component({ template: '' })
class Vazio {}

const A: Numero = {
  id: 7, instancia: 'atend-c2-1', apelido: 'Recepção', telefone: '5500000000007', status: 'conectado', status_em: null,
  principal: false, ativo: true, destino_padrao: null, conversas: 0,
};
const B: Numero = { ...A, id: 8, instancia: 'atend-c2-2', apelido: 'Dra. Ana', telefone: '5500000000008' };
const PAINEL: PainelDoCliente = {
  ...PAINEL_DE_OPERACAO, modo: 'cliente', cliente: { nome: 'Clínica Exemplo', nome_exibicao: null, tem_logo: false },
  responsavel: true, menu: ['inicio', 'conversas', 'configurar', 'whatsapp', 'conta'], numeros_limite: 2,
};
const CONFIG = {
  como_responde: 'ia_primeiro', instrucoes: 'x', informacoes: 'y', horario: null, fuso: 'America/Sao_Paulo',
  mensagem_ao_passar: 'z', avisar_sem_resposta_min: 15,
};

let http: HttpTestingController;
function preparar(): void {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({ providers: [provideRouter([{ path: '**', component: Vazio }]), provideHttpClient(), provideHttpClientTesting()] });
  http = TestBed.inject(HttpTestingController);
  TestBed.inject(PainelDoClienteService).painel.set(PAINEL);
}
afterEach(() => localStorage.clear());
function escolher(el: HTMLElement, valor: string): void {
  const c = el.querySelector<HTMLSelectElement>('[data-seletor-numero]') as HTMLSelectElement;
  c.value = valor;
  c.dispatchEvent(new Event('change', { bubbles: true }));
}

describe('Meu WhatsApp: o limite conta só os números ativos', () => {
  it('1 ativo + 1 desativado e limite 2: o botão aparece e a frase do limite não', async () => {
    preparar();
    const f = TestBed.createComponent(WhatsappPage);
    f.detectChanges();
    await estabilizar(f, 2);
    http.expectOne('/api/numeros').flush([A, { ...B, ativo: false }]);
    http.expectOne('/api/conta').flush({ prefixo_conexao: 'atend-c2-' });
    http.expectOne('/api/conta/termos').flush([]);
    http.expectOne('/api/conta/aceites').flush([]);
    await estabilizar(f, 2);
    const el = f.nativeElement as HTMLElement;
    expect(el.querySelector('[data-conectar-outro-botao]')).not.toBeNull();
    expect(el.querySelector('[data-limite-atingido]')).toBeNull();
  });
});

describe('IA (avançado) com dois números', () => {
  async function abrir() {
    const f = TestBed.createComponent(IaAvancadaPage);
    f.detectChanges();
    await estabilizar(f, 2);
    http.expectOne('/api/numeros').flush([A, B]);
    await estabilizar(f, 3);
    http.expectOne('/api/atendimento/numeros/7/agente').flush({ numero_id: 7, segmento: 'e', nome_do_modelo: 'E', versao_do_cliente: 1, versao_publicada: 1, atualizacao: null, ajustes: { proprios: {}, padrao: {} }, historico: [] });
    http.expectOne('/api/atendimento/numeros/7/config').flush({ ia_instrucoes: 'A', ia_base: 'baseA' });
    await estabilizar(f, 2);
    return { f, el: f.nativeElement as HTMLElement };
  }

  it('troca de número carrega o do escolhido e ignora a resposta atrasada do anterior', async () => {
    preparar();
    const { f, el } = await abrir();
    escolher(el, '8');
    await estabilizar(f);
    const r8 = http.expectOne('/api/atendimento/numeros/8/config');
    escolher(el, '7');
    await estabilizar(f);
    const r7 = http.expectOne('/api/atendimento/numeros/7/config');
    http.match('/api/atendimento/numeros/8/agente').concat(http.match('/api/atendimento/numeros/7/agente')).forEach((r) => r.flush({ numero_id: 7, segmento: 'e', nome_do_modelo: 'E', versao_do_cliente: 1, versao_publicada: 1, atualizacao: null, ajustes: { proprios: {}, padrao: {} }, historico: [] }));
    r7.flush({ ia_instrucoes: 'do 7', ia_base: 'b7' });
    r8.flush({ ia_instrucoes: 'do 8 atrasada', ia_base: 'b8' });
    await estabilizar(f, 2);
    expect((el.querySelector('#ia-instrucoes') as HTMLTextAreaElement).value).toBe('do 7');
  });

  it('com alteração não salva a troca fica bloqueada', async () => {
    preparar();
    const { f, el } = await abrir();
    const campo = el.querySelector('#ia-instrucoes') as HTMLTextAreaElement;
    campo.value = 'mudei';
    campo.dispatchEvent(new Event('input', { bubbles: true }));
    await estabilizar(f);
    expect((el.querySelector('[data-seletor-numero]') as HTMLSelectElement).disabled).toBe(true);
    escolher(el, '8');
    await estabilizar(f);
    http.expectNone('/api/atendimento/numeros/8/config');
  });
});

describe('Configurar a IA: cópia em andamento', () => {
  it('o seletor fica desativado durante a cópia e a resposta de A não entra se a tela já é outra', async () => {
    preparar();
    const f = TestBed.createComponent(ConfigurarPage);
    f.detectChanges();
    await estabilizar(f, 2);
    http.expectOne('/api/numeros').flush([A, B]);
    await estabilizar(f, 2);
    http.expectOne('/api/cliente/atendimento/7').flush(CONFIG);
    await estabilizar(f);
    const el = f.nativeElement as HTMLElement;
    (el.querySelector('[data-copiar-abrir]') as HTMLButtonElement).click();
    await estabilizar(f);
    (el.querySelector('[data-copiar-confirmar]') as HTMLButtonElement).click();
    await estabilizar(f);
    expect((el.querySelector('[data-seletor-numero]') as HTMLSelectElement).disabled).toBe(true);
    escolher(el, '8');
    await estabilizar(f);
    http.expectNone('/api/cliente/atendimento/8');
    http.expectOne('/api/cliente/atendimento/7/copiar-de/8').flush({ ...CONFIG, instrucoes: 'copiada' });
    await estabilizar(f, 2);
  });
});

describe('Conversas com dois números', () => {
  it('abre em "Todos" e o seletor filtra a lista por número', async () => {
    preparar();
    const f = TestBed.createComponent(ConversasPage);
    f.detectChanges();
    await estabilizar(f, 2);
    http.match('/api/numeros').forEach((r) => r.flush([A, B]));
    const primeira = http.expectOne((r) => r.url === '/api/atendimento/conversas');
    expect(primeira.request.params.has('numero_id')).toBe(false);
    primeira.flush([]);
    await estabilizar(f, 2);
    const el = f.nativeElement as HTMLElement;
    expect(Array.from(el.querySelectorAll('[data-seletor-numero] option')).map((o) => texto(o))).toEqual(['Todos', 'Recepção', 'Dra. Ana']);
    escolher(el, '8');
    await estabilizar(f);
    const filtrada = http.expectOne((r) => r.url === '/api/atendimento/conversas' && r.params.get('numero_id') === '8');
    filtrada.flush([]);
    expect(TestBed.inject(AtendimentoService).filtro().numeroId).toBe(8);
    f.destroy();
  });
});
