import { DestroyRef, Directive, ElementRef, computed, effect, inject, signal, untracked } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Observable, of } from 'rxjs';
import { ConfigAtendimento, ConfigAtendimentoAlteracao } from '../../core/api';
import { ComAlteracoesPendentes } from '../../shared/alteracoes-pendentes.guard';
import { Avisos } from '../../shared/avisos';
import { PerguntaConfirmacao, Confirmacao } from '../../shared/confirmacao';
import { avisarPrimeiroErro } from '../../shared/foco-erro';
import { NumeroContexto } from './numero-contexto';

// Spec 38, D8: o que as abas com formulário têm em comum. Cada uma diz quais campos são dela
// (`alteracao`), quando está inválida e como preencher a tela com a configuração salva; o resto
// (Salvar, foco no primeiro erro, aviso de alterações pendentes) é daqui.
@Directive({ host: { '(window:beforeunload)': 'avisarAoFecharAba($event)' } })
export abstract class AbaConfig implements ComAlteracoesPendentes {
  protected readonly ctx = inject(NumeroContexto);
  protected readonly avisos = inject(Avisos);
  protected readonly confirmacao = inject(Confirmacao);
  protected readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  protected readonly destroyRef = inject(DestroyRef);
  protected readonly salvando = signal(false);
  protected readonly soLeitura = this.ctx.soLeitura;

  // Só os campos desta aba que mudaram em relação ao salvo.
  protected abstract alteracao(): ConfigAtendimentoAlteracao;
  // Algum campo desta aba está inválido (o Salvar fica habilitado e o foco vai ao primeiro erro).
  protected abstract invalido(): boolean;
  // Preenche a tela com a configuração salva (ao abrir, ao trocar de número e depois de salvar).
  protected abstract aplicar(config: ConfigAtendimento): void;

  // Quem manda um campo sempre (o modo) diz aqui o que conta como mudança.
  protected temAlteracao(): boolean {
    return Object.keys(this.alteracao()).length > 0;
  }

  private readonly pendente = computed(() => !this.soLeitura() && !!this.ctx.config() && this.temAlteracao());

  constructor() {
    effect(() => {
      const config = this.ctx.config();
      if (config) untracked(() => this.aplicar(config));
    });
  }

  alteracoesPendentes(): boolean {
    return this.pendente();
  }

  // O guard de saída pergunta com o diálogo do design system.
  perguntarDescarte(pergunta: PerguntaConfirmacao): Observable<boolean> {
    return this.confirmacao.perguntar(pergunta);
  }

  protected avisarAoFecharAba(evento: BeforeUnloadEvent): void {
    if (this.alteracoesPendentes()) evento.preventDefault();
  }

  // Confirmação antes de enviar (ligar a IA); o padrão é seguir direto.
  protected confirmarEnvio(_alteracao: ConfigAtendimentoAlteracao): Observable<boolean> {
    return of(true);
  }

  protected salvar(evento: Event): void {
    evento.preventDefault();
    if (this.salvando() || this.soLeitura()) return;
    // Spec 37, D1: o Salvar fica habilitado; com erro, o foco vai ao primeiro campo inválido e nada é enviado.
    if (this.invalido()) {
      avisarPrimeiroErro(this.avisos, null, this.host.nativeElement);
      return;
    }
    const id = this.ctx.numeroId();
    const alteracao = this.alteracao();
    this.confirmarEnvio(alteracao)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe((sim) => {
        if (sim && this.ctx.mostrando(id)) this.enviar(id, alteracao);
      });
  }

  private enviar(id: number, alteracao: ConfigAtendimentoAlteracao): void {
    if (this.salvando()) return;
    this.salvando.set(true);
    this.ctx.salvar(id, alteracao).subscribe({
      next: () => {
        this.salvando.set(false);
        this.avisos.sucesso(this.ctx.noNumero(id, 'Configuração salva.'));
      },
      error: (e: unknown) => {
        this.salvando.set(false);
        this.avisos.erro(e, 'Não foi possível salvar a configuração.', this.ctx.outroNumero(id));
      },
    });
  }
}
