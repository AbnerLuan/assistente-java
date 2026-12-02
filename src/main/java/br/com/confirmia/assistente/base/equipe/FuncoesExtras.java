package br.com.confirmia.assistente.base.equipe;

import java.util.List;
import java.util.Optional;

import org.jspecify.annotations.Nullable;

/**
 * O catálogo das funções extras que a equipe libera por cliente (spec O, O5, D5): Administração &gt; Acessos do cliente. A lista mora aqui, no código, e cresce acrescentando
 * uma linha; o banco guarda só o histórico do que a equipe fez em cada cliente ({@code equipe.funcao_do_cliente}). Toda função nasce desligada (ou no limite padrão).
 *
 * <p>Há dois tipos: {@link Tipo#LIGA} (liga/desliga; o padrão é desligada) e {@link Tipo#LIMITE} (um número; o padrão vale enquanto a equipe não ajustar). Uma função de
 * liga pode destravar uma função técnica do painel ({@code permissao}, ver {@code FuncoesDoCliente}): ligada, ela deixa de ser barrada para o usuário daquele cliente.
 */
public final class FuncoesExtras {

	public enum Tipo {
		LIGA("liga"), LIMITE("limite");

		private final String valor;

		Tipo(String valor) {
			this.valor = valor;
		}

		public String valor() {
			return valor;
		}
	}

	/**
	 * Uma função extra. {@code padrao} é 0 (desligada) nas de liga e o limite inicial nas de limite; {@code maximo} só vale nas de limite; {@code permissao} é a função
	 * técnica do painel que a liga destrava (nula quando não destrava nenhuma).
	 */
	public record Funcao(String chave, String rotulo, String descricao, Tipo tipo, int padrao, int maximo, @Nullable String permissao) {
	}

	public static final String ENVIO_EM_MASSA = "envio_em_massa";
	public static final String NUMEROS_DE_WHATSAPP = "numeros_whatsapp";
	public static final String AGENDA = "agenda";

	public static final List<Funcao> CATALOGO = List.of(
			new Funcao(ENVIO_EM_MASSA, "Envio em massa",
					"Mandar a mesma mensagem a uma lista de contatos, com intervalo aleatório, janela de horário e as travas de proteção do número.", Tipo.LIGA,
					0, 0,
					"atendimento_envio_massa"),
			new Funcao(NUMEROS_DE_WHATSAPP, "Números de WhatsApp", "Quantos números de WhatsApp o cliente pode conectar.", Tipo.LIMITE, 1, 100, null),
			new Funcao(AGENDA, "Agenda",
					"Marcar, remarcar e cancelar horários de verdade, com profissionais, salas e serviços, pela IA, pelo painel e pelo grupo da equipe.",
					Tipo.LIGA, 0, 0,
					null));

	private FuncoesExtras() {
	}

	public static Optional<Funcao> achar(String chave) {
		return CATALOGO.stream().filter(f -> f.chave().equals(chave)).findFirst();
	}

	/** A função técnica do painel que está atrás de alguma função extra de liga (a barreira a deixa passar só quando a extra está ligada para o cliente). */
	public static boolean liberavel(String permissao) {
		return CATALOGO.stream().anyMatch(f -> permissao.equals(f.permissao()));
	}
}
