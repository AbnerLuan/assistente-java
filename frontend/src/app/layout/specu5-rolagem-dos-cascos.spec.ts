// Spec U5, U2: os dois cascos (equipe e cliente) ligam o utilitário de rolagem no <main> deles. Cascos reais, API simulada, dados sintéticos.
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { AguardandoService } from '../atendimento/aguardando.service';
import { NAVEGAR_PARA_FORA } from '../core/auth.service';
import { Eu, Status } from '../core/api';
import { EuService } from '../core/eu.service';
import { StatusService } from '../core/status.service';
import { PAINEL_DE_OPERACAO, PainelDoCliente, PainelDoClienteService } from '../cliente/painel-do-cliente.service';
import { ShellDoCliente } from '../cliente/shell-do-cliente';
import { estabilizar } from '../test/spec40';
import { Shell } from './shell';

@Component({ selector: 'app-vazio-cascos', template: '<p>tela</p>' })
class Vazio {}

class AguardandoFalso {
  readonly total = signal<number | null>(0);
  readonly temFila = signal(false);
  readonly lista = signal([]);
  readonly acompanhar = vi.fn();
}

const PAINEL: PainelDoCliente = {
  ...PAINEL_DE_OPERACAO,
  modo: 'cliente',
  cliente: { nome: 'Clínica Exemplo', nome_exibicao: null, tem_logo: false },
  responsavel: true,
  menu: ['inicio', 'conversas', 'conta'],
};

const STATUS = {
  evolution: { estado: 'open' },
  conversas: { total: 1, autorizadas: 1, pendentes: 0 },
  ultima_mensagem_em: null,
  perfil: 'ATENDIMENTO',
} as Status;
const EQUIPE: Eu = { tipo: 'master', id: null, login: null, nome: 'Administrador', trocar_senha: false, permissoes: {} };

function preparar(): Router {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: '**', component: Vazio }]),
      provideHttpClient(),
      provideHttpClientTesting(),
      { provide: StatusService, useValue: { status: signal<Status | null>(STATUS), erro: signal(false), atualizar: () => undefined } },
      { provide: AguardandoService, useClass: AguardandoFalso },
      { provide: NAVEGAR_PARA_FORA, useValue: vi.fn() },
    ],
  });
  return TestBed.inject(Router);
}

async function rolar(fixture: ComponentFixture<unknown>, router: Router, seletor: string, de: string, para: string, topo = 400): Promise<number> {
  const main = (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>(seletor)!;
  await router.navigateByUrl(de);
  await estabilizar(fixture);
  main.scrollTop = topo;
  await router.navigateByUrl(para);
  await estabilizar(fixture);
  return main.scrollTop;
}

afterEach(() => localStorage.clear());

describe('Casco da equipe: rolagem ao trocar de página (spec U5, U2)', () => {
  async function abrir(): Promise<{ fixture: ComponentFixture<Shell>; router: Router }> {
    const router = preparar();
    TestBed.inject(EuService).eu.set(EQUIPE);
    const fixture = TestBed.createComponent(Shell);
    fixture.detectChanges();
    await estabilizar(fixture);
    return { fixture, router };
  }

  it('o casco liga o utilitário: outra página abre no topo do main.shell__conteudo', async () => {
    const { fixture, router } = await abrir();
    expect(await rolar(fixture, router, 'main.shell__conteudo', '/numeros', '/custos')).toBe(0);
    fixture.destroy();
  });

  it.each([
    ['/conversas', '/conversas/9'],
    ['/conversas/9', '/conversas/9/memoria/fatos'],
    ['/agentes', '/agentes/novo'],
    ['/numeros/4', '/numeros/4/conexao'],
    ['/equipe/clientes/3/conversas', '/equipe/clientes/3/conversas/15'],
    ['/atendimento', '/atendimento/15'],
  ])('lista e detalhe da mesma base (%s -> %s) mantêm a rolagem', async (de, para) => {
    const { fixture, router } = await abrir();
    expect(await rolar(fixture, router, 'main.shell__conteudo', de, para)).toBe(400);
    fixture.destroy();
  });
});

describe('Casco do cliente: rolagem ao trocar de página (spec U5, U2)', () => {
  async function abrir(): Promise<{ fixture: ComponentFixture<ShellDoCliente>; router: Router }> {
    const router = preparar();
    TestBed.inject(PainelDoClienteService).painel.set(PAINEL);
    const fixture = TestBed.createComponent(ShellDoCliente);
    fixture.detectChanges();
    await estabilizar(fixture);
    return { fixture, router };
  }

  it('o casco liga o utilitário: outra página abre no topo do main.cliente-conteudo', async () => {
    const { fixture, router } = await abrir();
    expect(await rolar(fixture, router, 'main.cliente-conteudo', '/cliente', '/cliente/conta')).toBe(0);
    fixture.destroy();
  });

  it('a conversa aberta pela lista do cliente é outra tela e abre no topo (decisão do Lote 1)', async () => {
    const { fixture, router } = await abrir();
    expect(await rolar(fixture, router, 'main.cliente-conteudo', '/cliente/conversas', '/cliente/conversas/9')).toBe(0);
    fixture.destroy();
  });

  it('as abas do número no "ver como" mantêm a rolagem', async () => {
    const { fixture, router } = await abrir();
    expect(await rolar(fixture, router, 'main.cliente-conteudo', '/cliente/whatsapp/numero/4', '/cliente/whatsapp/numero/4/conexao')).toBe(400);
    fixture.destroy();
  });
});
