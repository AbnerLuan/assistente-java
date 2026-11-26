package br.com.confirmia.assistente.base.limites;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;

/**
 * O aviso de limite (spec F3, D15): uma linha em {@code aviso_de_limite} por (cliente, tipo, período, limiar), inserida com
 * {@code ON CONFLICT DO NOTHING}; só quem inseriu loga o {@code WARN}, então o aviso sai uma vez por período em qualquer número de instâncias. Não
 * sai WhatsApp nem e-mail (a equipe só existe na F4, que lê a tabela). O limiar é o nível do aviso: 80 = o aviso a que percentual a configuração
 * mandar, 100 = limite atingido.
 */
@Component
public class AvisosDeLimite {

	private static final Logger log = LoggerFactory.getLogger(AvisosDeLimite.class);
	private static final DateTimeFormatter SEGUNDOS = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss");

	/** O que foi medido; o texto é o do {@code CHECK} de {@code aviso_de_limite.tipo}. */
	public enum Tipo {
		CUSTO_IA_MES("custo_ia_mes"), MENSAGENS_POR_HORA("mensagens_por_hora"), ENVIO_EM_MASSA_DIA("envio_em_massa_dia");

		private final String texto;

		Tipo(String texto) {
			this.texto = texto;
		}

		String texto() {
			return texto;
		}
	}

	private final JdbcClient jdbc;
	private final Clock relogio;
	private @Nullable TransactionTemplate aninhada;

	AvisosDeLimite(JdbcClient jdbc, Clock relogio) {
		this.jdbc = jdbc;
		this.relogio = relogio;
	}

	/**
	 * O INSERT roda num savepoint (transação aninhada): no PostgreSQL uma falha de SQL aborta a transação inteira de quem chamou (o devidos do envio em
	 * massa, a preparação do pedido), e o aviso nunca pode estragar o trabalho que o pediu. Por método, para quem monta a classe sem o Spring (sem
	 * transação em volta, o INSERT vai direto).
	 */
	@Autowired(required = false)
	void transacoes(PlatformTransactionManager gerente) {
		var modelo = new TransactionTemplate(gerente);
		modelo.setPropagationBehavior(TransactionDefinition.PROPAGATION_NESTED);
		this.aninhada = modelo;
	}

	/**
	 * Grava o aviso do cliente do contexto. {@code true} = este processo inseriu e logou; {@code false} = já existia (ou a gravação falhou: o aviso
	 * nunca derruba quem o pediu).
	 */
	public boolean registrar(Tipo tipo, String periodo, int limiar, BigDecimal valor, BigDecimal limite) {
		try {
			String agora = LocalDateTime.now(relogio).truncatedTo(ChronoUnit.SECONDS).format(SEGUNDOS);
			Integer inseridas = aninhada == null ? inserir(tipo, periodo, limiar, valor, limite, agora)
					: aninhada.execute(status -> inserir(tipo, periodo, limiar, valor, limite, agora));
			if (inseridas == null || inseridas == 0) {
				return false;
			}
			log.warn("Limite de {} do cliente {} no período {}: nível {} (consumo {} de {})", tipo.texto(),
					ContextoDoCliente.atual().map(Object::toString).orElse("?"), periodo, limiar, valor.stripTrailingZeros().toPlainString(),
					limite.stripTrailingZeros().toPlainString());
			return true;
		}
		catch (RuntimeException falha) {
			// Só o tipo: a mensagem de SQL pode trazer dado
			log.error("Não gravei o aviso de limite {} ({})", tipo.texto(), falha.getClass().getSimpleName());
			return false;
		}
	}

	private int inserir(Tipo tipo, String periodo, int limiar, BigDecimal valor, BigDecimal limite, String agora) {
		return jdbc.sql("INSERT INTO aviso_de_limite (tipo, periodo, limiar, valor, limite, criado_em) VALUES (?, ?, ?, ?, ?, ?) ON CONFLICT DO NOTHING")
				.param(tipo.texto()).param(periodo).param(limiar).param(valor).param(limite).param(agora).update();
	}
}
