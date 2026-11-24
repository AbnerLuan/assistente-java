// QA da spec 24a (painel), CA24a.19 no guard: a tela que oferece perguntarDescarte pergunta com o
// diálogo dela (os dois editores, Confirmacao); quem não oferece (Conversas, Memória)
// continua com o Confirmacao; PERGUNTA_DESCARTE com os textos de hoje; sessão encerrada e destino
// /login não perguntam. Nenhuma rede.
import { EnvironmentInjector, runInInjectionContext } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { ActivatedRouteSnapshot, RouterStateSnapshot, provideRouter } from '@angular/router';
import { Observable, of } from 'rxjs';
import { AuthService } from '../core/auth.service';
import {
  ComAlteracoesPendentes,
  PERGUNTA_DESCARTE,
  alteracoesPendentesGuard,
} from './alteracoes-pendentes.guard';
import { Confirmacao, PerguntaConfirmacao } from './confirmacao';

let confirmacao: { perguntar: ReturnType<typeof vi.fn> };

function rodar(tela: ComAlteracoesPendentes, destino = '/agentes'): unknown {
  return runInInjectionContext(TestBed.inject(EnvironmentInjector), () =>
    alteracoesPendentesGuard(
      tela,
      {} as ActivatedRouteSnapshot,
      { url: '/agentes/1' } as RouterStateSnapshot,
      { url: destino } as RouterStateSnapshot,
    ),
  );
}

beforeEach(() => {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  confirmacao = { perguntar: vi.fn(() => of(false)) };
  TestBed.configureTestingModule({
    providers: [
      provideRouter([]),
      provideHttpClient(),
      provideHttpClientTesting(),
      { provide: Confirmacao, useValue: confirmacao },
    ],
  });
});

afterEach(() => localStorage.clear());

describe('CA24a.19 alteracoesPendentesGuard', () => {
  it('test_ca24a_19_pergunta_descarte_com_os_textos_de_hoje', () => {
    expect(PERGUNTA_DESCARTE).toEqual({
      titulo: 'Descartar alterações?',
      mensagem: 'Há alterações que ainda não foram salvas. Se sair agora, elas se perdem.',
      confirmar: 'Descartar e sair',
      cancelar: 'Continuar editando',
    });
    expect('perigo' in PERGUNTA_DESCARTE).toBe(false);
  });

  it('test_ca24a_19_tela_com_perguntar_descarte_usa_o_dialogo_dela', () => {
    const resposta = of(true);
    const perguntarDescarte = vi.fn((_p: PerguntaConfirmacao): Observable<boolean> => resposta);
    const r = rodar({ alteracoesPendentes: () => true, perguntarDescarte });
    expect(perguntarDescarte).toHaveBeenCalledTimes(1);
    expect(perguntarDescarte.mock.calls[0][0]).toBe(PERGUNTA_DESCARTE);
    expect(r).toBe(resposta);
    expect(confirmacao.perguntar).not.toHaveBeenCalled();
  });

  it('test_ca24a_19_tela_legada_continua_com_o_confirmacao', () => {
    rodar({ alteracoesPendentes: () => true });
    expect(confirmacao.perguntar).toHaveBeenCalledTimes(1);
    expect(confirmacao.perguntar.mock.calls[0][0]).toBe(PERGUNTA_DESCARTE);
  });

  it('test_ca24a_19_limpo_sessao_encerrada_e_login_nao_perguntam', () => {
    const perguntarDescarte = vi.fn(() => of(false));
    expect(rodar({ alteracoesPendentes: () => false, perguntarDescarte })).toBe(true);
    for (const destino of ['/login', '/login?motivo=expirou', '/login#x', '/login/']) {
      expect(rodar({ alteracoesPendentes: () => true, perguntarDescarte }, destino), destino).toBe(true);
    }
    expect(perguntarDescarte).not.toHaveBeenCalled();
    // /loginx não é o login
    rodar({ alteracoesPendentes: () => true, perguntarDescarte }, '/loginx');
    expect(perguntarDescarte).toHaveBeenCalledTimes(1);
    // Sessão encerrada (401 do interceptor, Sair)
    TestBed.inject(AuthService).limpar();
    expect(rodar({ alteracoesPendentes: () => true, perguntarDescarte })).toBe(true);
    expect(perguntarDescarte).toHaveBeenCalledTimes(1);
    expect(confirmacao.perguntar).not.toHaveBeenCalled();
  });
});
