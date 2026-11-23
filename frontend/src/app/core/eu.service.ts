import { Injectable, Injector, computed, inject, signal } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable, catchError, finalize, map, of, shareReplay } from 'rxjs';
import { Eu, FuncaoPainel, NivelPermissao } from './api';
import { AuthService } from './auth.service';

const ORDEM_DOS_NIVEIS: NivelPermissao[] = ['ver', 'editar'];

// Spec 13. Quem está logado (GET /api/eu) e o que pode. O servidor confere tudo de novo: o painel
// só esconde o que ele já recusa.
//
// Sem o /api/eu carregado (ainda não chegou ou ninguém pediu), as funções valem como antes dos
// usuários e só as telas do administrador ficam escondidas. Se ele falhou numa sessão de usuário
// (sub "u:<id>"), nada vale: o guard mostra o erro com "Tentar de novo". O app carrega ao abrir com
// sessão (app.config.ts) e o AuthService depois de cada login de usuário.
@Injectable({ providedIn: 'root' })
export class EuService {
  private readonly http = inject(HttpClient);
  // Pelo Injector, na hora: o AuthService também depende deste serviço
  private readonly injector = inject(Injector);

  readonly eu = signal<Eu | null>(null);
  readonly carregando = signal(false);
  // O último /api/eu falhou (erro de rede, 5xx ou corpo que não é um "eu")
  readonly falhou = signal(false);

  private pedido: Observable<Eu | null> | null = null;

  readonly master = computed(() => this.eu()?.tipo === 'master');
  readonly usuario = computed(() => this.eu()?.tipo === 'usuario');
  readonly trocarSenha = computed(() => this.eu()?.trocar_senha === true);
  // Usuário sem nenhuma função: só a tela "Sem acesso" e o Sair.
  readonly semFuncoes = computed(() => {
    const eu = this.eu();
    return eu?.tipo === 'usuario' && !Object.keys(eu.permissoes ?? {}).length;
  });

  // Um pedido só por vez: o guard e a tela que pedem juntos esperam o mesmo. Falha vira null.
  carregar(): Observable<Eu | null> {
    if (this.pedido) return this.pedido;
    this.carregando.set(true);
    this.pedido = this.http.get<Eu>('/api/eu').pipe(
      map((eu) => (eu && typeof eu === 'object' && !Array.isArray(eu) ? eu : null)),
      catchError(() => of(null)),
      map((eu) => {
        this.eu.set(eu);
        this.falhou.set(eu === null);
        return eu;
      }),
      finalize(() => {
        this.carregando.set(false);
        this.pedido = null;
      }),
      shareReplay(1),
    );
    return this.pedido;
  }

  limpar(): void {
    this.eu.set(null);
    this.falhou.set(false);
  }

  // Sem saber as permissões de um usuário, o painel não libera nada. Na sessão do administrador,
  // segue como antes.
  bloqueado(): boolean {
    return this.eu() === null && this.falhou() && sessaoDeUsuario(this.injector.get(AuthService).token());
  }

  // Login sem usuário e passe do outro painel só abrem a sessão do administrador: ele pode tudo, e
  // não precisa do /api/eu para navegar (a tela de Usuários pede o catálogo de funções quando abre).
  definirMaster(): void {
    this.falhou.set(false);
    this.eu.set({
      tipo: 'master',
      id: null,
      login: null,
      nome: 'Administrador',
      trocar_senha: false,
      permissoes: {},
    });
  }

  pode(funcao: FuncaoPainel, nivel: NivelPermissao = 'ver'): boolean {
    const eu = this.eu();
    if (!eu) return !this.bloqueado();
    if (eu.tipo === 'master') return true;
    const tem = eu.permissoes?.[funcao];
    return !!tem && ORDEM_DOS_NIVEIS.indexOf(tem) >= ORDEM_DOS_NIVEIS.indexOf(nivel);
  }

  podeEditar(funcao: FuncaoPainel): boolean {
    return this.pode(funcao, 'editar');
  }
}

// O painel só lê o sub do JWT (a assinatura é do servidor): "u:<id>" é sessão de usuário do painel.
export function sessaoDeUsuario(token: string | null): boolean {
  const meio = token?.split('.')[1];
  if (!meio) return false;
  try {
    const json = atob(meio.replace(/-/g, '+').replace(/_/g, '/'));
    const sub = (JSON.parse(json) as { sub?: unknown } | null)?.sub;
    return typeof sub === 'string' && sub.startsWith('u:');
  } catch {
    return false;
  }
}
