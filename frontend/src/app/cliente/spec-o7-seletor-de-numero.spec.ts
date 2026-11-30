// Spec O, O7 (CAO7.2 e CAO7.3 no front): o seletor de número onde antes se assumia um só. Configurar a IA (cada número com a sua configuração e "Copiar a configuração de outro número"),
// Início, Relatórios e Conversas ("Todos" por padrão, com a opção de um número) e a página dos números ignorados. Com um número só, nenhum seletor aparece.
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Numero } from '../core/api';
import { estabilizar, texto } from '../test/spec40';
import { ConfigurarPage } from './configurar.page';
import { AtendimentoDoCliente } from './configurar.service';
import { InicioPage } from './inicio.page';
import { PAINEL_DE_OPERACAO, PainelDoCliente, PainelDoClienteService } from './painel-do-cliente.service';
import { RelatoriosPage } from './relatorios/relatorios.page';
import { SeletorDeNumero } from './seletor-de-numero';

@Component({ template: '' })
class Vazio {}

const RECEPCAO: Numero = {
  id: 7,
  instancia: 'atend-c2-1',
  apelido: 'Recepção',
  telefone: '5500000000007',
  status: 'conectado',
  status_em: '2026-10-15T10:00:00',
  principal: false,
  ativo: true,
  destino_padrao: null,
  conversas: 0,
};
const DRA_ANA: Numero = { ...RECEPCAO, id: 8, instancia: 'atend-c2-2', apelido: 'Dra. Ana', telefone: '5500000000008' };

const CONFIG_DA_RECEPCAO: AtendimentoDoCliente = {
  como_responde: 'ia_primeiro',
  instrucoes: 'Fale como a Recepção',
  informacoes: 'Abrimos às 8h',
  horario: { seg: [['08:00', '12:00']] },
  fuso: 'America/Sao_Paulo',
  mensagem_ao_passar: 'Já chamo a equipe',
  avisar_sem_resposta_min: 15,
};
const CONFIG_DA_ANA: AtendimentoDoCliente = { ...CONFIG_DA_RECEPCAO, instrucoes: 'Fale como a Dra. Ana', informacoes: 'Atendo às terças' };

const PAINEL: PainelDoCliente = {
  ...PAINEL_DE_OPERACAO,
  modo: 'cliente',
  cliente: { nome: 'Clínica Exemplo', nome_exibicao: null, tem_logo: false },
  responsavel: true,
  menu: ['inicio', 'conversas', 'configurar', 'whatsapp', 'relatorios', 'conta'],
  primeiros_passos: null,
  numeros_limite: 2,
};

let http: HttpTestingController;

function preparar(): void {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [provideRouter([{ path: '**', component: Vazio }]), provideHttpClient(), provideHttpClientTesting()],
  });
  http = TestBed.inject(HttpTestingController);
  TestBed.inject(PainelDoClienteService).painel.set(PAINEL);
}

afterEach(() => localStorage.clear());

function escolher(el: HTMLElement, seletor: string, valor: string): void {
  const campo = el.querySelector<HTMLSelectElement>(seletor) as HTMLSelectElement;
  campo.value = valor;
  campo.dispatchEvent(new Event('change', { bubbles: true }));
}

describe('SeletorDeNumero', () => {
  it('só aparece com mais de um número; "Todos" só quando a tela pede', async () => {
    preparar();
    const fixture = TestBed.createComponent(SeletorDeNumero);
    fixture.componentRef.setInput('numeros', [{ id: 7, apelido: 'Recepção' }]);
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).querySelector('[data-seletor-numero]')).toBeNull();
    fixture.componentRef.setInput('numeros', [
      { id: 7, apelido: 'Recepção' },
      { id: 8, apelido: 'Dra. Ana' },
    ]);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    expect(Array.from(el.querySelectorAll('option')).map((o) => texto(o))).toEqual(['Recepção', 'Dra. Ana']);
    fixture.componentRef.setInput('comTodos', true);
    fixture.detectChanges();
    expect(Array.from(el.querySelectorAll('option')).map((o) => texto(o))).toEqual(['Todos', 'Recepção', 'Dra. Ana']);
    let escolhido: number | null | undefined;
    fixture.componentInstance.escolher.subscribe((v) => (escolhido = v));
    escolher(el, '[data-seletor-numero]', '8');
    expect(escolhido).toBe(8);
    escolher(el, '[data-seletor-numero]', '');
    expect(escolhido).toBeNull();
  });
});

describe('Configurar a IA com dois números (CAO7.2)', () => {
  async function abrir(numeros: Numero[]): Promise<{ el: HTMLElement; fixture: ComponentFixture<ConfigurarPage> }> {
    const fixture = TestBed.createComponent(ConfigurarPage);
    fixture.detectChanges();
    await estabilizar(fixture, 2);
    http.expectOne('/api/numeros').flush(numeros);
    await estabilizar(fixture, 2);
    http.expectOne('/api/cliente/atendimento/7').flush(CONFIG_DA_RECEPCAO);
    await estabilizar(fixture);
    return { el: fixture.nativeElement as HTMLElement, fixture };
  }

  it('com um número só, nenhum seletor e nenhum "Copiar a configuração de outro número"', async () => {
    preparar();
    const { el } = await abrir([RECEPCAO]);
    expect(el.querySelector('[data-seletor-numero]')).toBeNull();
    expect(el.querySelector('[data-copiar]')).toBeNull();
  });

  it('o seletor troca de número e carrega a configuração do escolhido, sem misturar com a do outro', async () => {
    preparar();
    const { el, fixture } = await abrir([RECEPCAO, DRA_ANA]);
    expect(Array.from(el.querySelectorAll('[data-seletor-numero] option')).map((o) => texto(o))).toEqual(['Recepção', 'Dra. Ana']);
    escolher(el, '[data-seletor-numero]', '8');
    await estabilizar(fixture);
    http.expectOne('/api/cliente/atendimento/8').flush(CONFIG_DA_ANA);
    await estabilizar(fixture);
    (el.querySelector('[data-etapa="sabe"]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    expect((el.querySelector('textarea') as HTMLTextAreaElement).value).toContain('Fale como a Dra. Ana');
    fixture.destroy();
  });

  it('"Copiar a configuração de outro número" pede confirmação, copia no servidor e mostra a copiada', async () => {
    preparar();
    const { el, fixture } = await abrir([RECEPCAO, DRA_ANA]);
    expect(texto(el.querySelector('[data-copiar-abrir]'))).toBe('Copiar a configuração de outro número');
    (el.querySelector('[data-copiar-abrir]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    // o outro número (a Dra. Ana) é a origem; o destino é o que está na tela (a Recepção)
    expect(Array.from(el.querySelectorAll('[data-copiar-origem] option')).map((o) => texto(o))).toEqual(['Dra. Ana']);
    http.expectNone('/api/cliente/atendimento/7/copiar-de/8');
    (el.querySelector('[data-copiar-confirmar]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    const pedido = http.expectOne('/api/cliente/atendimento/7/copiar-de/8');
    expect(pedido.request.method).toBe('POST');
    pedido.flush(CONFIG_DA_ANA);
    await estabilizar(fixture);
    http.match('/api/cliente/painel').forEach((r) => r.flush(PAINEL));
    expect(texto(el.querySelector('[data-salvo]') ?? el)).toContain('Configuração copiada.');
    expect(el.querySelector('[data-copiar-confirmar]')).toBeNull();
    fixture.destroy();
  });

  it('cancelar a cópia não chama o servidor', async () => {
    preparar();
    const { el, fixture } = await abrir([RECEPCAO, DRA_ANA]);
    (el.querySelector('[data-copiar-abrir]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    (el.querySelector('[data-copiar-cancelar]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    http.expectNone('/api/cliente/atendimento/7/copiar-de/8');
    expect(el.querySelector('[data-copiar-abrir]')).not.toBeNull();
    fixture.destroy();
  });
});

describe('Início com dois números (CAO7.3)', () => {
  const INICIO = {
    periodo: { desde: '2026-10-09', ate: '2026-10-15' },
    atendidas: 3,
    fora_do_horario: null,
    primeira_resposta_mediana_s: null,
    esperando_agora: 0,
    sem_resposta_agora: 0,
    passadas_para_a_equipe: 0,
    anterior: { atendidas: 1, fora_do_horario: null, primeira_resposta_mediana_s: null },
    retomadas: null,
    proximos_passos: null,
  };

  it('abre em "Todos" (sem numero_id) e, ao escolher um número, pede só o dele', async () => {
    preparar();
    const fixture = TestBed.createComponent(InicioPage);
    fixture.detectChanges();
    await estabilizar(fixture, 2);
    http.match('/api/numeros').forEach((r) => r.flush([RECEPCAO, DRA_ANA]));
    const primeiro = http.expectOne((r) => r.url === '/api/cliente/inicio');
    expect(primeiro.request.params.has('numero_id')).toBe(false);
    primeiro.flush(INICIO);
    http.match('/api/cliente/painel').forEach((r) => r.flush(PAINEL));
    await estabilizar(fixture, 2);
    const el = fixture.nativeElement as HTMLElement;
    expect(Array.from(el.querySelectorAll('[data-seletor-numero] option')).map((o) => texto(o))).toEqual(['Todos', 'Recepção', 'Dra. Ana']);
    escolher(el, '[data-seletor-numero]', '8');
    await estabilizar(fixture, 2);
    const doNumero = http.expectOne((r) => r.url === '/api/cliente/inicio' && r.params.get('numero_id') === '8');
    doNumero.flush({ ...INICIO, atendidas: 1 });
    http.match('/api/cliente/painel').forEach((r) => r.flush(PAINEL));
    await estabilizar(fixture, 2);
    // voltar a "Todos" tira o filtro
    escolher(el, '[data-seletor-numero]', '');
    await estabilizar(fixture, 2);
    const todos = http.expectOne((r) => r.url === '/api/cliente/inicio');
    expect(todos.request.params.has('numero_id')).toBe(false);
    todos.flush(INICIO);
    http.match('/api/cliente/painel').forEach((r) => r.flush(PAINEL));
    fixture.destroy();
  });
});

describe('Relatórios com dois números (CAO7.3)', () => {
  it('a prévia leva o número escolhido na consulta; "Todos" não leva nada', async () => {
    preparar();
    const fixture = TestBed.createComponent(RelatoriosPage);
    fixture.detectChanges();
    await estabilizar(fixture, 2);
    http.match('/api/numeros').forEach((r) => r.flush([RECEPCAO, DRA_ANA]));
    http.expectOne('/api/cliente/relatorios').flush([]);
    await estabilizar(fixture, 2);
    const el = fixture.nativeElement as HTMLElement;
    expect(Array.from(el.querySelectorAll('[data-seletor-numero] option')).map((o) => texto(o))).toEqual(['Todos', 'Recepção', 'Dra. Ana']);
    escolher(el, '[data-seletor-numero]', '7');
    await estabilizar(fixture);
    const rota = TestBed.inject(Router);
    const navegar = vi.spyOn(rota, 'navigate').mockResolvedValue(true);
    (el.querySelector('[data-acao="previa"]') as HTMLButtonElement).click();
    expect(navegar).toHaveBeenCalledTimes(1);
    const extras = navegar.mock.calls[0][1] as { queryParams: Record<string, unknown> };
    expect(extras.queryParams['numero']).toBe(7);
    fixture.destroy();
  });
});
