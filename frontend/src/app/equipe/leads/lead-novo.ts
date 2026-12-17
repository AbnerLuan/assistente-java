import { ChangeDetectionStrategy, Component, inject, output, signal } from '@angular/core';
import { apararComoServidor, caracteres } from '../../shared/aparar';
import { NichoDoLead, VolumeDoLead } from '../../core/api';
import { LeadsService, NICHOS_DO_LEAD, VOLUMES_DO_LEAD, erroDosLeads, normalizarWhatsapp } from './leads.service';

const NOME_MINIMO = 2;
const NOME_MAXIMO = 60;

// Spec LD, LD4: "Cadastrar lead", o formulário igual ao do site (nome, WhatsApp, tipo de negócio e, se quiser, quantas mensagens por dia) para quem chamou pelo botão direto do WhatsApp.
// As mesmas regras do servidor; o servidor decide (422 vira frase na linha do campo).
@Component({
  selector: 'app-lead-novo',
  changeDetection: ChangeDetectionStrategy.OnPush,
  styles: `
    :host {
      display: block;
    }
    .lead-novo {
      display: grid;
      grid-template-columns: repeat(auto-fit, minmax(14rem, 1fr));
      gap: var(--otz-space-md);
      align-items: start;
    }
    .lead-novo__acoes {
      display: flex;
      flex-wrap: wrap;
      gap: var(--otz-space-sm);
      align-items: center;
    }
  `,
  template: `
    <form class="otz-card lead-novo" data-form-lead (submit)="salvar($event)" novalidate aria-label="Cadastrar lead">
      <div class="otz-campo" [class.otz-campo--invalido]="erroNome()">
        <label class="otz-campo__rotulo" for="lead-nome">Nome</label>
        <input class="otz-campo__controle" id="lead-nome" maxlength="60" autocomplete="off" [value]="nome()" (input)="nome.set(valorDe($event))" [attr.aria-invalid]="erroNome() ? 'true' : null" />
        @if (erroNome()) {
          <p class="otz-campo__erro" role="alert" data-erro-nome><i class="pi pi-exclamation-circle" aria-hidden="true"></i><span>{{ erroNome() }}</span></p>
        }
      </div>
      <div class="otz-campo" [class.otz-campo--invalido]="erroWhatsapp()">
        <label class="otz-campo__rotulo" for="lead-whatsapp">WhatsApp com DDD</label>
        <input class="otz-campo__controle" id="lead-whatsapp" inputmode="tel" autocomplete="off" placeholder="(42) 99999-9999" [value]="whatsapp()" (input)="whatsapp.set(valorDe($event))" [attr.aria-invalid]="erroWhatsapp() ? 'true' : null" />
        @if (erroWhatsapp()) {
          <p class="otz-campo__erro" role="alert" data-erro-whatsapp><i class="pi pi-exclamation-circle" aria-hidden="true"></i><span>{{ erroWhatsapp() }}</span></p>
        }
      </div>
      <div class="otz-campo">
        <label class="otz-campo__rotulo" for="lead-nicho">Tipo de negócio</label>
        <select class="otz-campo__controle" id="lead-nicho" (change)="nicho.set(valorDeNicho($event))">
          @for (n of nichos; track n.valor) {
            <option [value]="n.valor" [selected]="n.valor === nicho()">{{ n.rotulo }}</option>
          }
        </select>
      </div>
      <div class="otz-campo">
        <label class="otz-campo__rotulo" for="lead-volume">Mensagens por dia (opcional)</label>
        <select class="otz-campo__controle" id="lead-volume" (change)="volume.set(valorDeVolume($event))">
          <option value="" [selected]="volume() === ''">Não informado</option>
          @for (v of volumes; track v.valor) {
            <option [value]="v.valor" [selected]="v.valor === volume()">{{ v.rotulo }}</option>
          }
        </select>
      </div>
      @if (erro()) {
        <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro><i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ erro() }}</span></div>
      }
      <div class="lead-novo__acoes">
        <button class="otz-botao" type="submit" data-salvar-lead [disabled]="salvando()">Cadastrar lead</button>
        <button class="otz-botao otz-botao--secundario" type="button" data-cancelar-lead (click)="cancelado.emit()">Cancelar</button>
      </div>
    </form>
  `,
})
export class LeadNovo {
  private readonly servico = inject(LeadsService);

  readonly criado = output<void>();
  readonly cancelado = output<void>();

  protected readonly nichos = NICHOS_DO_LEAD;
  protected readonly volumes = VOLUMES_DO_LEAD;
  protected readonly nome = signal('');
  protected readonly whatsapp = signal('');
  protected readonly nicho = signal<NichoDoLead>('estetica');
  protected readonly volume = signal<VolumeDoLead | ''>('');
  protected readonly erroNome = signal('');
  protected readonly erroWhatsapp = signal('');
  protected readonly erro = signal('');
  protected readonly salvando = signal(false);

  protected valorDe(evento: Event): string {
    return (evento.target as HTMLInputElement | HTMLSelectElement).value;
  }

  protected valorDeNicho(evento: Event): NichoDoLead {
    return this.valorDe(evento) as NichoDoLead;
  }

  protected valorDeVolume(evento: Event): VolumeDoLead | '' {
    return this.valorDe(evento) as VolumeDoLead | '';
  }

  // Valida na tela o que dá para dizer antes de ir ao servidor; o que escrever errado fica na tela (nada é apagado).
  private validar(): boolean {
    const nome = apararComoServidor(this.nome());
    const minusculo = nome.toLowerCase();
    this.erroNome.set(
      caracteres(nome) < NOME_MINIMO || caracteres(nome) > NOME_MAXIMO
        ? 'Informe o nome (de 2 a 60 caracteres).'
        : minusculo.includes('http') || minusculo.includes('www.') || minusculo.includes('<')
          ? 'O nome não pode ter link nem código.'
          : '',
    );
    this.erroWhatsapp.set(normalizarWhatsapp(this.whatsapp()) ? '' : 'Confira o WhatsApp: use o DDD e o número, como (42) 99999-9999.');
    return !this.erroNome() && !this.erroWhatsapp();
  }

  protected salvar(evento: Event): void {
    evento.preventDefault();
    if (this.salvando()) return;
    this.erro.set('');
    if (!this.validar()) return;
    this.salvando.set(true);
    const volume = this.volume();
    this.servico
      .cadastrar({ nome: apararComoServidor(this.nome()), whatsapp: this.whatsapp(), nicho: this.nicho(), volume: volume === '' ? null : volume })
      .subscribe({
        next: () => {
          this.salvando.set(false);
          this.criado.emit();
        },
        error: (e: unknown) => {
          this.salvando.set(false);
          this.erro.set(erroDosLeads(e));
        },
      });
  }
}
