import { ChangeDetectionStrategy, Component, computed, input, signal } from '@angular/core';
import { AcessoNaFicha } from './qualidade-da-ia/acesso-na-ficha';

const MOTIVO_MINIMO = 3;
const MOTIVO_MAXIMO = 500;

// Spec O, O5: a faixa de uma aba da ficha que opera o cliente pelo acesso da F4: avisa que a abertura fica registrada, mostra o modo ("só leitura" ou "editando") e pede o motivo para
// "Passar a editar". A mesma da aba Qualidade da IA (O2), para as abas novas; quem hospeda provê o AcessoNaFicha e o passa aqui.
@Component({
  selector: 'app-faixa-do-acesso-da-ficha',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (acesso().erro(); as e) {
      <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro-acesso>
        <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ e }}</span>
      </div>
    } @else if (acesso().encerrado()) {
      <div class="otz-mensagem otz-mensagem--alerta" role="alert" data-acesso-encerrado>
        <i class="pi pi-exclamation-triangle" aria-hidden="true"></i><span>Acesso encerrado. Reabra a aba para continuar.</span>
      </div>
    } @else if (acesso().modo(); as modo) {
      <section class="otz-card" aria-label="Acesso da equipe a este cliente" data-acesso [attr.data-modo]="modo">
        @if (modo === 'ver') {
          <p data-texto-acesso>{{ textoVer() }}</p>
          @if (!pedindo()) {
            <div class="otz-secao__acoes">
              <button type="button" class="otz-botao" data-acao="passar-a-editar" (click)="pedindo.set(true)">Passar a editar</button>
            </div>
          } @else {
            <form class="otz-grade" novalidate (submit)="$event.preventDefault(); editar()" data-form-editar>
              <p class="otz-campo__ajuda">Editar abre um acesso novo, registrado na auditoria do cliente com o seu nome e o motivo; cada mudança também fica registrada.</p>
              <div class="otz-campo">
                <label class="otz-campo__rotulo" for="faixa-motivo">Motivo (de {{ minimo }} a {{ maximo }} caracteres)</label>
                <textarea class="otz-campo__controle" id="faixa-motivo" rows="2" data-motivo [maxLength]="maximo" [value]="motivo()"
                  (input)="motivo.set($any($event.target).value)"></textarea>
              </div>
              @if (acesso().erroAoEditar(); as e) {
                <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro-editar>
                  <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ e }}</span>
                </div>
              }
              <div class="otz-secao__acoes">
                <button type="submit" class="otz-botao" data-acao="confirmar-editar" [disabled]="!motivoValido() || acesso().passando()">Passar a editar</button>
                <button type="button" class="otz-botao otz-botao--secundario" data-acao="cancelar-editar" (click)="cancelar()">Cancelar</button>
              </div>
            </form>
          }
        } @else {
          <p data-texto-acesso>Você está editando este cliente. Cada mudança fica registrada na auditoria dele. O acesso se encerra ao sair desta aba.</p>
        }
      </section>
    } @else {
      <p role="status" data-abrindo>Abrindo o acesso ao cliente…</p>
    }
  `,
})
export class FaixaDoAcessoDaFicha {
  readonly acesso = input.required<AcessoNaFicha>();
  readonly textoVer = input('Você está vendo este cliente só para leitura. A abertura fica registrada na auditoria dele. Para mudar algo, passe a editar.');

  protected readonly minimo = MOTIVO_MINIMO;
  protected readonly maximo = MOTIVO_MAXIMO;
  protected readonly pedindo = signal(false);
  protected readonly motivo = signal('');
  protected readonly motivoValido = computed(() => {
    const t = [...this.motivo().trim()].length;
    return t >= MOTIVO_MINIMO && t <= MOTIVO_MAXIMO;
  });

  protected editar(): void {
    if (!this.motivoValido()) return;
    this.acesso().passarParaEditar(this.motivo().trim(), () => {
      this.pedindo.set(false);
      this.motivo.set('');
    });
  }

  protected cancelar(): void {
    this.pedindo.set(false);
    this.motivo.set('');
  }
}
