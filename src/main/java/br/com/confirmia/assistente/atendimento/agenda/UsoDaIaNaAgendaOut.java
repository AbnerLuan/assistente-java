package br.com.confirmia.assistente.atendimento.agenda;

import java.math.BigDecimal;
import java.util.List;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/**
 * O uso da IA na agenda de um período (AG8, DG8.7): só para a equipe do Deu Retorno pelo acesso à ficha (custo em dólar não aparece ao cliente, como na O4). Só números: nenhum texto de
 * contato. Dinheiro em dólar como {@link BigDecimal}.
 */
@JsonPropertyOrder({"periodo", "pedidos_com_ferramentas", "voltas_por_pedido", "fora_do_contrato_com_ferramenta", "marcacoes_pela_ia",
		"custo_das_marcacoes_usd",
		"custo_por_marcacao_usd", "comandos", "envios_ativos"})
public record UsoDaIaNaAgendaOut(Periodo periodo, @JsonProperty("pedidos_com_ferramentas") long pedidosComFerramentas,
		@JsonProperty("voltas_por_pedido") Voltas voltasPorPedido, @JsonProperty("fora_do_contrato_com_ferramenta") long foraDoContratoComFerramenta,
		@JsonProperty("marcacoes_pela_ia") long marcacoesPelaIa, @JsonProperty("custo_das_marcacoes_usd") BigDecimal custoDasMarcacoesUsd,
		@JsonProperty("custo_por_marcacao_usd") @Nullable BigDecimal custoPorMarcacaoUsd,
		@JsonInclude(JsonInclude.Include.NON_NULL) @Nullable Comandos comandos,
		@JsonProperty("envios_ativos") List<Envio> enviosAtivos) {

	public record Periodo(String desde, String ate, int dias) {
	}

	/** A média e o p90 (posto mais próximo) das voltas do laço por pedido; nulos sem pedido. */
	public record Voltas(@Nullable Double media, @Nullable Integer p90) {
	}

	/** Os comandos do grupo da equipe: quantos, o custo total e o custo por comando (vem da {@code agenda_comando}, AG7). */
	public record Comandos(long total, @JsonProperty("custo_usd") BigDecimal custoUsd,
			@JsonProperty("custo_por_comando_usd") @Nullable BigDecimal custoPorComandoUsd) {
	}

	public record Envio(String tipo, String estado, long total) {
	}
}
