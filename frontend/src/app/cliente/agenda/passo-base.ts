import {
  ChangeDetectionStrategy,
  Component,
  Directive,
  ElementRef,
  effect,
  inject,
  input,
  output,
  signal,
  untracked,
} from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { Confirmacao } from '../../shared/confirmacao';
import { focarPrimeiroErro } from '../../shared/foco-erro';
import { ConfiguracaoDaAgendaOut } from './agenda.tipos';
import { ErrosDeCampo } from './validacoes-da-agenda';

// Spec AG2: o que os quatro passos (e as quatro abas) têm em comum. O passo guarda o rascunho; quem grava é ele, item por item (DAG2.19);
// a página só relê a configuração depois do passo gravar tudo.
@Directive()
export abstract class PassoDaAgenda {
  readonly config = input.required<ConfiguracaoDaAgendaOut>();
  // Primeira vez (assistente): Voltar e Continuar; depois (abas): Salvar e Descartar
  readonly guiado = input(false);
  readonly primeiro = input(false);
  readonly editavel = input(true);

  // Gravou tudo: a página relê a configuração (e, no assistente, avança)
  readonly salvou = output<void>();
  readonly voltou = output<void>();
  readonly sujo = output<boolean>();

  protected readonly host = inject<ElementRef<HTMLElement>>(ElementRef).nativeElement;
  protected readonly confirmacao = inject(Confirmacao);
  protected readonly salvando = signal(false);
  protected readonly erroGeral = signal<string | null>(null);
  protected readonly avisoDeSalvo = signal(false);
  protected readonly sujoAgora = signal(false);

  // A fotografia do que está gravado, para dizer se há alteração
  private fotografiaGravada = '';

  constructor() {
    // Config nova (primeira carga ou depois de gravar): o rascunho volta a ser o que está no servidor
    effect(() => {
      const c = this.config();
      untracked(() => {
        this.carregar(c);
        this.erroGeral.set(null);
        this.fixarGravado();
      });
    });
    effect(() => {
      const atual = this.fotografiaAtual();
      untracked(() => {
        const mudou = atual !== this.fotografiaGravada;
        this.sujoAgora.set(mudou);
        this.sujo.emit(mudou);
      });
    });
  }

  protected abstract carregar(config: ConfiguracaoDaAgendaOut): void;
  // Só o que a pessoa pode ter mexido (sem erros, sem abertos/fechados): lê signals, então o efeito acompanha
  protected abstract fotografiaAtual(): string;
  protected abstract gravar(): Promise<boolean>;
  abstract descartar(): void;

  protected fixarGravado(): void {
    this.fotografiaGravada = this.fotografiaAtual();
    this.sujoAgora.set(false);
    this.sujo.emit(false);
  }

  alteracoesPendentes(): boolean {
    return this.fotografiaAtual() !== this.fotografiaGravada;
  }

  protected async enviar(): Promise<void> {
    if (this.salvando() || !this.editavel()) return;
    this.salvando.set(true);
    this.erroGeral.set(null);
    this.avisoDeSalvo.set(false);
    try {
      const ok = await this.gravar();
      if (ok) {
        this.avisoDeSalvo.set(!this.guiado());
        this.salvou.emit();
      } else {
        // Espera o DOM mostrar o erro antes de levar o foco ao primeiro campo marcado
        setTimeout(() => focarPrimeiroErro(null, this.host), 0);
      }
    } finally {
      this.salvando.set(false);
    }
  }

  protected perguntar(titulo: string, mensagem: string, confirmar: string): Promise<boolean> {
    return firstValueFrom(this.confirmacao.perguntar({ titulo, mensagem, confirmar, cancelar: 'Voltar' }));
  }

  // "Há 2 compromissos marcados com Carla. Eles continuam marcados; só não serão oferecidos horários novos."
  protected perguntarDesativar(nome: string, futuros: number): Promise<boolean> {
    const quantos = futuros === 1 ? 'Há 1 compromisso marcado' : `Há ${futuros} compromissos marcados`;
    return this.perguntar(
      `Desativar ${nome}?`,
      `${quantos} com ${nome}. Eles continuam marcados; só não serão oferecidos horários novos.`,
      'Desativar',
    );
  }

  protected mensagemDe(erros: ErrosDeCampo): string {
    return Object.values(erros).join(' ');
  }
}

// Os botões de baixo de cada passo: Voltar/Continuar no assistente; Salvar/Descartar nas abas. Sem permissão de editar, nada.
@Component({
  selector: 'app-acoes-do-passo',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (editavel()) {
      <div class="cliente-acoes">
        @if (guiado()) {
          @if (!primeiro()) {
            <button type="button" class="otz-botao otz-botao--secundario cliente-alvo" data-voltar (click)="voltar.emit()">
              Voltar
            </button>
          }
          @if (!semContinuar()) {
            <button type="submit" class="otz-botao cliente-alvo" data-continuar [disabled]="salvando()">
              {{ salvando() ? 'Salvando…' : 'Continuar' }}
            </button>
          }
        } @else {
          <button type="submit" class="otz-botao cliente-alvo" data-salvar [disabled]="!sujo() || salvando()">
            {{ salvando() ? 'Salvando…' : 'Salvar' }}
          </button>
          <button
            type="button"
            class="otz-botao otz-botao--secundario cliente-alvo"
            data-descartar
            [disabled]="!sujo() || salvando()"
            (click)="descartar.emit()"
          >
            Descartar alterações
          </button>
        }
      </div>
    }
  `,
  styleUrl: '../cliente.css',
})
export class AcoesDoPasso {
  readonly guiado = input(false);
  readonly primeiro = input(false);
  readonly editavel = input(true);
  readonly salvando = input(false);
  readonly sujo = input(false);
  // O último passo põe o próprio botão ("Ligar a agenda") no lugar do Continuar
  readonly semContinuar = input(false);
  readonly voltar = output<void>();
  readonly descartar = output<void>();
}
