import { Injectable, inject, signal } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable, tap } from 'rxjs';

// Spec P, P4 (D16): a equipe da clínica. Dois perfis prontos em vez da grade de funções; o responsável vem da conta e não se concede por aqui.
export type PerfilDaEquipe = 'recepcao' | 'gestao' | 'responsavel' | 'personalizado';
export type PerfilConcedivel = 'recepcao' | 'gestao';

export interface PessoaDaEquipe {
  id: number;
  nome: string;
  login: string;
  perfil: PerfilDaEquipe;
  ativo: boolean;
  ultimo_login_em: string | null;
}

// A senha temporária só existe nesta resposta: o serviço nunca a guarda, quem chama a mostra uma vez
export interface ConviteDaEquipe {
  id: number;
  login: string;
  senha_temporaria: string;
}

export interface MudancaNaEquipe {
  nome?: string;
  perfil?: PerfilDaEquipe;
  ativo?: boolean;
}

export const ROTULO_DO_PERFIL: Record<PerfilDaEquipe, string> = {
  recepcao: 'Recepção',
  gestao: 'Gestão',
  responsavel: 'Responsável',
  personalizado: 'Personalizado',
};

export const DESCRICAO_DO_PERFIL: Record<PerfilConcedivel, string> = {
  recepcao: 'Atende as conversas, responde aos pacientes e vê quem está esperando.',
  gestao:
    'Tudo da recepção, mais configurar a IA, cuidar do WhatsApp e do que a IA não deve responder.',
};

const URL_DA_EQUIPE = '/api/cliente/usuarios';

function valida(corpo: unknown): corpo is PessoaDaEquipe[] {
  return (
    Array.isArray(corpo) &&
    corpo.every(
      (p) =>
        !!p &&
        typeof p === 'object' &&
        typeof (p as PessoaDaEquipe).id === 'number' &&
        typeof (p as PessoaDaEquipe).login === 'string' &&
        typeof (p as PessoaDaEquipe).ativo === 'boolean',
    )
  );
}

// O que o servidor respondeu, na língua da dona da clínica. O detalhe do 409 e do 403 é um código fixo.
export function mensagemDaEquipe(status: number, detalhe: unknown): string | null {
  if (status === 409) {
    if (detalhe === 'limite_de_usuarios')
      return 'O seu plano chegou ao limite de pessoas ativas. Desative alguém ou fale com a gente.';
    if (detalhe === 'proprio_responsavel')
      return 'Você não pode desativar nem rebaixar a si mesmo, nem gerar a sua própria senha por aqui.';
    if (detalhe === 'ultimo_responsavel')
      return 'A clínica precisa de pelo menos um responsável ativo.';
    return 'Já existe uma pessoa com esse e-mail.';
  }
  if (status === 403 && detalhe === 'perfil_acima_do_seu')
    return 'Você não pode dar um acesso maior do que o seu.';
  if (status === 403 && detalhe === 'cliente_pendente')
    return 'A sua conta ainda não foi liberada.';
  if (status === 403 && detalhe === 'somente_leitura') return 'Esta conta está só em leitura.';
  return null;
}

@Injectable({ providedIn: 'root' })
export class EquipeService {
  private readonly http = inject(HttpClient);

  readonly lista = signal<PessoaDaEquipe[] | null>(null);
  readonly falhou = signal(false);

  carregar(): void {
    this.http.get<unknown>(URL_DA_EQUIPE).subscribe({
      next: (corpo) => {
        this.falhou.set(!valida(corpo));
        this.lista.set(valida(corpo) ? corpo : null);
      },
      error: () => {
        this.falhou.set(true);
        this.lista.set(null);
      },
    });
  }

  convidar(nome: string, email: string, perfil: PerfilConcedivel): Observable<ConviteDaEquipe> {
    return this.http
      .post<ConviteDaEquipe>(URL_DA_EQUIPE, { nome, email, perfil })
      .pipe(tap(() => this.carregar()));
  }

  mudar(id: number, mudanca: MudancaNaEquipe): Observable<PessoaDaEquipe> {
    return this.http
      .put<PessoaDaEquipe>(`${URL_DA_EQUIPE}/${id}`, mudanca)
      .pipe(tap(() => this.carregar()));
  }

  novaSenha(id: number): Observable<{ senha_temporaria: string }> {
    return this.http.post<{ senha_temporaria: string }>(`${URL_DA_EQUIPE}/${id}/senha`, {});
  }

  limpar(): void {
    this.lista.set(null);
    this.falhou.set(false);
  }
}
