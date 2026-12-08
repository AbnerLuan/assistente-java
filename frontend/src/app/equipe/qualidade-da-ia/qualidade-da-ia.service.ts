import { HttpClient } from '@angular/common/http';
import { DestroyRef, Injectable, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ConfigAtendimento, ModoAtendimento, ModoDoNumero, Numero, ResumoSugestoes } from '../../core/api';
import { periodoDoFiltro } from '../../atendimento/indicadores/indicadores.service';
import { mensagemErro } from '../../shared/erro';
import { AcessoNaFicha } from './acesso-na-ficha';

// Spec O, O2: o que a aba Qualidade da IA lê e muda além da lista de sugestões (essa é do SombraService): os números do cliente com o modo de cada um, o modo acompanhado (sombra) e o
// resumo da semana. Tudo pelas rotas de sempre, com o token do acesso da equipe ao cliente.
@Injectable()
export class QualidadeDaIaService {
  private readonly http = inject(HttpClient);
  private readonly acesso = inject(AcessoNaFicha);
  // Ao sair da aba ou trocar de cliente, o que ainda está em voo é descartado: nada do cliente anterior chega ao novo
  private readonly destruida = inject(DestroyRef);

  readonly numeros = signal<Numero[]>([]);
  readonly modos = signal<Record<number, ModoAtendimento>>({});
  // O término previsto do acompanhado por número (ISO local), de GET /api/atendimento/modos; nulo fora dele
  readonly termino = signal<Record<number, string | null>>({});
  readonly semana = signal<ResumoSugestoes | null>(null);
  readonly erro = signal<string | null>(null);
  readonly salvando = signal<number | null>(null);

  carregarNumeros(): void {
    const contexto = this.acesso.httpContext();
    this.http.get<Numero[]>('/api/numeros', { context: contexto }).pipe(takeUntilDestroyed(this.destruida)).subscribe({
      next: (lista) => {
        this.numeros.set(lista);
        this.erro.set(null);
        for (const n of lista) {
          this.http.get<ConfigAtendimento>(`/api/atendimento/numeros/${n.id}/config`, { context: contexto }).pipe(takeUntilDestroyed(this.destruida)).subscribe({
            next: (c) => this.modos.update((m) => ({ ...m, [n.id]: c.modo })),
            error: () => undefined,
          });
        }
      },
      error: (e: unknown) => this.erro.set(mensagemErro(e, 'Não foi possível carregar os números do cliente.')),
    });
    this.carregarTermino();
  }

  // Se a lista não vier, a linha do término fica de fora, o resto da aba segue e a tela avisa
  private carregarTermino(): void {
    this.http.get<ModoDoNumero[]>('/api/atendimento/modos', { context: this.acesso.httpContext() }).pipe(takeUntilDestroyed(this.destruida)).subscribe({
      next: (lista) => this.termino.set(Object.fromEntries(lista.map((m) => [m.numero_id, m.acompanhado_ate ?? null]))),
      error: () => this.erro.set('Não foi possível carregar o término do acompanhado.'),
    });
  }

  // Liga (sombra) ou desliga o modo acompanhado: a rota de sempre da configuração do número, pelo acesso de editar (a auditoria do cliente grava a escrita)
  definirModo(numeroId: number, modo: ModoAtendimento, depois?: () => void): void {
    if (this.salvando() !== null) return;
    this.salvando.set(numeroId);
    this.erro.set(null);
    this.http.put<ConfigAtendimento>(`/api/atendimento/numeros/${numeroId}/config`, { modo }, { context: this.acesso.httpContext() }).pipe(takeUntilDestroyed(this.destruida)).subscribe({
      next: (c) => {
        this.salvando.set(null);
        this.modos.update((m) => ({ ...m, [numeroId]: c.modo }));
        this.carregarTermino();
        depois?.();
      },
      error: (e: unknown) => {
        this.salvando.set(null);
        this.erro.set(mensagemErro(e, 'Não foi possível mudar o modo do número.'));
      },
    });
  }

  carregarSemana(): void {
    const periodo = periodoDoFiltro({ preset: '7d', desde: null, ate: null, numeroId: null });
    if (!('desde' in periodo)) return;
    this.http
      .get<ResumoSugestoes>('/api/atendimento/sugestoes/resumo', { params: { desde: periodo.desde }, context: this.acesso.httpContext() })
      .pipe(takeUntilDestroyed(this.destruida))
      .subscribe({
        next: (r) => this.semana.set(r),
        error: () => this.semana.set(null),
      });
  }
}
