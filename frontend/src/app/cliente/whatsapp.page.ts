import { ChangeDetectionStrategy, Component, computed, inject, viewChild } from '@angular/core';
import { RouterLink } from '@angular/router';
import { AuthService } from '../core/auth.service';
import { AbaConexao } from '../numeros/numero/aba-conexao';
import { NumerosService } from '../numeros/numeros.service';

// O termo e a regra de "em dia" moram na aba Conexão (spec O, O3); as páginas e os testes de antes seguem importando daqui
export { AVISO_DO_TERMO_ATUALIZADO, TERMO_DE_RISCO, termoEmDia } from '../numeros/numero/aba-conexao';

// Meu WhatsApp (spec P, P2, D8; spec O, O3): o número do negócio, conectado ou não, e o caminho para conectar ou reconectar com o QR em tela cheia. É só a aba Conexão da página do
// número, a mesma da equipe: o termo de conexão vem antes de conectar, e apagar, desligar e desconectar o número são da equipe (não há botão para isso e o servidor recusa: 403).
// A equipe que olha o painel do cliente pelo "ver como" ganha o atalho para a página do número com todas as abas.
@Component({
  selector: 'app-whatsapp-do-cliente',
  imports: [AbaConexao, RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { '[class.wa-com-aceite]': 'conexao()?.termoPendente() != null' },
  styleUrl: './cliente.css',
  template: `
    <h1 class="otz-cabecalho-pagina__titulo">Meu WhatsApp</h1>

    @if (abasDaEquipe(); as destino) {
      <section class="otz-card" aria-labelledby="wa-abas-da-equipe" data-abas-da-equipe>
        <h2 class="otz-secao__titulo" id="wa-abas-da-equipe">WhatsApp e IA (equipe)</h2>
        <p class="otz-kpi__referencia">Quem responde, limites, horário, equipe, contatos e comandos deste número, com as ações que só a equipe faz.</p>
        <a class="otz-botao cliente-alvo" [routerLink]="destino" data-abrir-abas>Abrir todas as abas do número</a>
      </section>
    }

    <app-aba-conexao />
  `,
})
export class WhatsappPage {
  private readonly auth = inject(AuthService);
  private readonly numeros = inject(NumerosService);
  protected readonly conexao = viewChild(AbaConexao);

  // Só na aba do "ver como": a página completa do número (o servidor também barra o usuário do cliente nas rotas dela)
  protected readonly abasDaEquipe = computed(() => {
    const primeiro = this.numeros.lista()[0];
    return this.auth.emModoAcesso() && primeiro ? ['/cliente/whatsapp/numero', primeiro.id] : null;
  });
}
