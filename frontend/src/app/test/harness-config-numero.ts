// Ajudante de teste da spec 38 (importado pelos testes da config do número que antes montavam o
// ConfigNumeroPage inteiro): a config virou uma aba por assunto, cada uma com o próprio formulário.
// `ConfigNumeroPage` aqui é um hospedeiro de teste que monta TODAS as abas de um número de uma vez, com o
// mesmo NumeroContexto, para que os testes de campo continuem achando os campos pelo mesmo id. O que é de
// formulário (Salvar, PUT, guard) os testes dizem de qual aba é, com `formDa(aba)`.
import { ChangeDetectionStrategy, Component, inject, input, untracked, effect, viewChild } from '@angular/core';
import { Observable } from 'rxjs';
import { idDaRota } from '../conversas/conversas.service';
import { ComAlteracoesPendentes } from '../shared/alteracoes-pendentes.guard';
import { Confirmacao, PerguntaConfirmacao } from '../shared/confirmacao';
import { NumerosService } from '../numeros/numeros.service';
import { AbaComandos } from '../numeros/numero/aba-comandos';
import { AbaContatos } from '../numeros/numero/aba-contatos';
import { AbaEquipe } from '../numeros/numero/aba-equipe';
import { AbaHorario } from '../numeros/numero/aba-horario';
import { AbaLimites } from '../numeros/numero/aba-limites';
import { AbaQuemResponde } from '../numeros/numero/aba-quem-responde';
import { NumeroContexto } from '../numeros/numero/numero-contexto';

export { LIMITE_AUTORIZADOS, normalizarTelefone } from '../numeros/numero/aba-comandos';

@Component({
  selector: 'app-teste-config-numero',
  imports: [AbaQuemResponde, AbaContatos,AbaLimites, AbaHorario, AbaEquipe, AbaComandos],
  providers: [NumeroContexto],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <app-aba-quem-responde />
    <app-aba-contatos />
    @if (ctx.comandos()) {
      <app-aba-comandos />
    } @else {
      <app-aba-limites />
      <app-aba-horario />
      <app-aba-equipe />
    }
  `,
})
export class ConfigNumeroPage implements ComAlteracoesPendentes {
  protected readonly ctx = inject(NumeroContexto);
  private readonly confirmacao = inject(Confirmacao);
  private readonly numeros = inject(NumerosService);
  readonly numeroId = input.required<number, unknown>({ transform: idDaRota });
  private readonly quem = viewChild(AbaQuemResponde);
  private readonly limites = viewChild(AbaLimites);
  private readonly horario = viewChild(AbaHorario);
  private readonly equipe = viewChild(AbaEquipe);
  private readonly comandos = viewChild(AbaComandos);

  constructor() {
    effect(() => {
      const id = this.numeroId();
      untracked(() => this.ctx.abrir(id));
    });
    if (this.numeros.lista().length === 0) this.numeros.carregar(true);
  }

  // O guard de saída pergunta uma vez se QUALQUER aba tem alteração pendente.
  alteracoesPendentes(): boolean {
    const abas = [this.quem(), this.limites(), this.horario(), this.equipe(), this.comandos()];
    return abas.some((a) => !!a?.alteracoesPendentes());
  }

  perguntarDescarte(p: PerguntaConfirmacao): Observable<boolean> {
    return this.confirmacao.perguntar(p);
  }
}

// Cada aba tem o próprio formulário: o Salvar dos testes antigos (um formulário só) vira "o formulário
// da aba que o teste acabou de mexer" (o último campo tocado), ou o que está com alteração pendente.
let ultimoFormTocado: HTMLFormElement | null = null;
if (typeof document !== 'undefined') {
  for (const tipo of ['input', 'change']) {
    document.addEventListener(
      tipo,
      (e) => {
        const f = (e.target as HTMLElement | null)?.closest?.('form');
        if (f) ultimoFormTocado = f as HTMLFormElement;
      },
      true,
    );
  }
}

export function formDoTeste(raiz: HTMLElement): HTMLFormElement {
  if (ultimoFormTocado && raiz.contains(ultimoFormTocado)) return ultimoFormTocado;
  const pendente = raiz.querySelector('[data-alteracoes-pendentes]')?.closest('form');
  return (pendente ?? raiz.querySelector('form')) as HTMLFormElement;
}

export function enviarFormDoTeste(raiz: HTMLElement): void {
  formDoTeste(raiz).dispatchEvent(new Event('submit', { cancelable: true }));
}

