import { Injectable, computed, effect, inject, signal, untracked } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable, catchError, map, of, tap } from 'rxjs';
import { AuthService } from '../core/auth.service';
import { BlocoDeDados, CampoCadastral, RespostaDoCep, VisaoDosDados } from './dados-cadastrais';
import { PainelDoClienteService } from './painel-do-cliente.service';

const URL = '/api/conta/dados-cadastrais';

function valida(corpo: unknown): corpo is VisaoDosDados {
  const dados = (corpo as { dados?: unknown } | null)?.dados;
  return !!dados && typeof dados === 'object' && !Array.isArray(dados);
}

// Spec D, D2: a ficha cadastral do cliente da sessão (a versão vigente), compartilhada entre Minha conta, o Início e Plano e pagamento.
@Injectable({ providedIn: 'root' })
export class DadosCadastraisService {
  private readonly http = inject(HttpClient);
  private readonly auth = inject(AuthService);
  private readonly painel = inject(PainelDoClienteService);

  readonly visao = signal<VisaoDosDados | null>(null);
  readonly falhou = signal(false);
  // Um bloco aberto por vez (D2.2)
  readonly aberto = signal<BlocoDeDados | null>(null);
  // O último bloco salvo (para o "Dados salvos.")
  readonly salvoEm = signal<BlocoDeDados | null>(null);

  // Só o responsável recebe a ficha toda (traz "completo")
  readonly completa = computed(() => this.visao()?.completo !== undefined);
  readonly faltaCompletar = computed(() => this.visao()?.completo === false);
  readonly emVerComo = computed(() => !!this.painel.painel()?.ver_como);
  readonly podeEditar = computed(() => {
    const v = this.visao();
    return !!v && this.completa() && v.somente_leitura === false && !this.emVerComo();
  });

  private doToken: string | null = null;
  private lendo = false;

  constructor() {
    // Sair da conta apaga a ficha da memória
    effect(() => {
      if (!this.auth.autenticado()) untracked(() => this.limpar());
    });
  }

  // Sempre relê (a ficha muda por fora: a equipe também edita); a leitura em curso não se repete
  carregar(): void {
    const token = this.auth.token();
    if (this.doToken !== token) {
      this.visao.set(null);
      this.aberto.set(null);
      this.doToken = token;
    }
    if (this.lendo) return;
    this.lendo = true;
    this.http.get<unknown>(URL).subscribe({
      next: (corpo) => {
        this.lendo = false;
        // A sessão mudou durante a leitura: a resposta é de outra pessoa, descarta e lê de novo
        if (this.auth.token() !== token) {
          this.carregar();
          return;
        }
        if (valida(corpo)) {
          this.visao.set(corpo);
          this.falhou.set(false);
        } else if (!this.visao()) {
          this.falhou.set(true);
        }
      },
      error: () => {
        this.lendo = false;
        if (this.auth.token() !== token) {
          this.carregar();
          return;
        }
        if (!this.visao()) this.falhou.set(true);
      },
    });
  }

  // O servidor mescla: só os campos enviados mudam
  salvar(corpo: Partial<Record<CampoCadastral, string | null>>): Observable<VisaoDosDados> {
    return this.http.put<VisaoDosDados>(URL, corpo).pipe(tap((v) => valida(v) && this.visao.set(v)));
  }

  // Nunca falha: qualquer erro vira "indisponivel" (a tela deixa os campos abertos)
  cep(cep: string): Observable<RespostaDoCep> {
    return this.http.get<RespostaDoCep>(`/api/conta/cep/${encodeURIComponent(cep)}`).pipe(
      map((r) => (r?.estado === 'achado' || r?.estado === 'nao_encontrado' ? r : ({ estado: 'indisponivel' } as const))),
      catchError(() => of({ estado: 'indisponivel' } as const)),
    );
  }

  limpar(): void {
    this.visao.set(null);
    this.falhou.set(false);
    this.aberto.set(null);
    this.salvoEm.set(null);
    this.doToken = null;
  }
}
