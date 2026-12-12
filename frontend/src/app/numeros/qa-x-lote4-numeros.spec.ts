// QA do lote 4 (CAX15.2): lista de Números do ATENDIMENTO nas bordas. API simulada.
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { provideSpartanHlm } from '@spartan-ng/helm/utils';
import { Eu, FuncaoPainel, MotivoIa, Numero, ResumoDoNumero, Status } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { EuService } from '../core/eu.service';
import { StatusService } from '../core/status.service';
import { NumerosPage } from './numeros.page';
import { NumerosService } from './numeros.service';
import { num, resumo } from '../test/pagina-numero';

let http: HttpTestingController;

function configurar(perfil: 'ATENDIMENTO' | 'PESSOAL', eu: Eu | 'master' = 'master'): void {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [
      provideRouter([]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      provideSpartanHlm(),
      {
        provide: StatusService,
        useValue: { status: signal({ perfil } as Status), erro: signal(false), atualizar: vi.fn() },
      },
    ],
  });
  http = TestBed.inject(HttpTestingController);
  if (eu === 'master') TestBed.inject(EuService).definirMaster();
  else TestBed.inject(EuService).eu.set(eu);
  TestBed.inject(NumerosService).lista.set([]);
}

function usuario(permissoes: Partial<Record<FuncaoPainel, 'ver' | 'editar'>>): Eu {
  return { tipo: 'usuario', id: 9, login: 'gestor', nome: 'Gestor', trocar_senha: false, permissoes } as unknown as Eu;
}

async function bombear(f: { detectChanges(): void }, vezes = 4): Promise<void> {
  for (let i = 0; i < vezes; i++) {
    f.detectChanges();
    await new Promise((r) => setTimeout(r, 0));
  }
  f.detectChanges();
}

interface Respostas {
  numeros: Numero[];
  resumos?: ResumoDoNumero[] | 'erro';
}

async function abrir(r: Respostas): Promise<ComponentFixture<NumerosPage>> {
  const f = TestBed.createComponent(NumerosPage);
  await bombear(f);
  http.match((x) => x.url === '/api/numeros').forEach((x) => x.flush(r.numeros));
  http.match((x) => x.url === '/api/atendimento/comandos').forEach((x) => x.flush({ numero_id: null, gateway_ativo: false }));
  http.match((x) => x.url === '/api/atendimento/modos').forEach((x) => x.flush([]));
  http.match((x) => x.url === '/api/atendimento/numeros/resumo').forEach((x) => {
    if (r.resumos === 'erro') x.flush({ detail: 'x' }, { status: 500, statusText: 'x' });
    else x.flush(r.resumos ?? []);
  });
  await bombear(f);
  return f;
}

const el = (f: ComponentFixture<unknown>) => f.nativeElement as HTMLElement;
const texto = (e: Element | null | undefined) => (e?.textContent ?? '').replace(/\s+/g, ' ').trim();
const linha = (f: ComponentFixture<unknown>, id: number) => el(f).querySelector<HTMLElement>(`tr[data-numero="${id}"]`)!;
const botoesDaTabela = (f: ComponentFixture<unknown>) =>
  Array.from(el(f).querySelectorAll<HTMLButtonElement>('tbody button')).filter((b) => !b.closest('app-ajuda'));

afterEach(() => localStorage.clear());

describe('QA X lote 4: CAX15.2 lista de Números nas bordas (ATENDIMENTO)', () => {
  beforeEach(() => configurar('ATENDIMENTO'));

  it('CAX15_2_qa_sem_nenhum_numero_nao_mostra_Sim_Nao_nem_instancia', async () => {
    const f = await abrir({ numeros: [], resumos: [] });
    expect(el(f).querySelectorAll('tr[data-numero]').length).toBe(0);
    expect(el(f).textContent).not.toMatch(/Ouvido|atend-|undefined|NaN/);
    f.destroy();
  });

  it('CAX15_2_qa_apelido_vazio_nao_deixa_a_linha_sem_nenhum_identificador_clicavel', async () => {
    const f = await abrir({ numeros: [num(1, '', { telefone: '5500000000001' })], resumos: [resumo(1)] });
    const l = linha(f, 1);
    // sem apelido nem nome da conexão, a pessoa precisa de algo para reconhecer/abrir o número
    expect(texto(l.querySelector('td[data-rotulo="Número"]')).length).toBeGreaterThan(0);
    f.destroy();
  });

  it('CAX15_2_qa_apelido_com_unicode_e_html_e_telefone_aparecem_como_texto_e_a_instancia_nao_vaza', async () => {
    const f = await abrir({ numeros: [num(1, '<b>Loja</b> Ñandú 🚀', { instancia: 'atend-secreta-9', telefone: '5500000000001' })], resumos: [resumo(1)] });
    const l = linha(f, 1);
    expect(l.querySelector('b')).toBeNull();
    expect(texto(l)).toContain('<b>Loja</b> Ñandú 🚀');
    expect(el(f).innerHTML).not.toContain('atend-secreta-9');
    f.destroy();
  });

  it('CAX15_2_qa_dez_numeros_ativos_e_desativados_alternados_cada_linha_tem_Sim_ou_Nao', async () => {
    const numeros = Array.from({ length: 10 }, (_, i) => num(i + 1, `Loja ${i + 1}`, { ativo: i % 2 === 0 }));
    const f = await abrir({ numeros, resumos: numeros.map((n) => resumo(n.id)) });
    for (const n of numeros) {
      const tag = linha(f, n.id).querySelector(`td[data-rotulo="Recebendo mensagens"] ${n.ativo ? '[data-ativo]' : '[data-inativo]'}`);
      expect(texto(tag), `número ${n.id}`).toBe(n.ativo ? 'Sim' : 'Não');
      expect(linha(f, n.id).querySelector(n.ativo ? '[data-inativo]' : '[data-ativo]')).toBeNull();
    }
    f.destroy();
  });

  it('CAX15_2_qa_falha_do_resumo_nao_derruba_a_coluna_Recebendo_mensagens', async () => {
    const f = await abrir({ numeros: [num(1, 'Loja Centro')], resumos: 'erro' });
    expect(texto(linha(f, 1).querySelector('td[data-rotulo="Recebendo mensagens"]'))).toMatch(/Sim/);
    f.destroy();
  });
});
