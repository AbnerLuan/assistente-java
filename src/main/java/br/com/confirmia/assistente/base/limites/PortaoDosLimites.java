package br.com.confirmia.assistente.base.limites;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Optional;

import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.limites.AvisosDeLimite.Tipo;
import br.com.confirmia.assistente.base.limites.LimitesDoCliente.Limites;

/**
 * Onde o código pergunta "o cliente do contexto passou do limite?" (spec F3, D14 e D15): cada método lê o limite e o consumo, registra o aviso devido
 * e devolve se o teto foi atingido. Quem chama decide o que fazer (transferir, adiar, só registrar). O limite é macio: duas threads podem passar
 * juntas do teto por uma unidade cada (aceito, sem trava). Sem limite ({@code null}) nunca bloqueia e nunca grava aviso.
 */
@Component
public class PortaoDosLimites {

	/** O nível do aviso que sai ao atingir o limite; o outro, 80, sai ao chegar ao percentual configurado do custo do mês. */
	static final int LIMITE_ATINGIDO = 100;
	static final int AVISO_ANTECIPADO = 80;

	private static final DateTimeFormatter MES = DateTimeFormatter.ofPattern("uuuu-MM");
	private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH");

	private final LimitesDoCliente limites;
	private final ConsumoDoCliente consumo;
	private final AvisosDeLimite avisos;
	private final PropriedadesDosLimites propriedades;
	private final Clock relogio;

	PortaoDosLimites(LimitesDoCliente limites, ConsumoDoCliente consumo, AvisosDeLimite avisos, PropriedadesDosLimites propriedades, Clock relogio) {
		this.limites = limites;
		this.consumo = consumo;
		this.avisos = avisos;
		this.propriedades = propriedades;
		this.relogio = relogio;
	}

	/** O custo de IA do mês chegou ao teto (aviso ao passar do percentual configurado e ao chegar a 100%). */
	public boolean custoEstourado() {
		BigDecimal teto = limites.doCliente().custoIaMesUsd();
		if (teto == null) {
			return false;
		}
		BigDecimal custo = consumo.custoDoMes();
		String periodo = LocalDate.now(relogio).format(MES);
		boolean estourado = custo.compareTo(teto) >= 0;
		if (estourado) {
			avisos.registrar(Tipo.CUSTO_IA_MES, periodo, LIMITE_ATINGIDO, custo, teto);
		}
		if (custo.multiply(BigDecimal.valueOf(100)).compareTo(teto.multiply(BigDecimal.valueOf(propriedades.avisoPercentual()))) >= 0) {
			avisos.registrar(Tipo.CUSTO_IA_MES, periodo, AVISO_ANTECIPADO, custo, teto);
		}
		return estourado;
	}

	/** As mensagens da última hora chegaram ao teto: o que é proativo (envio em massa e lembrete) espera; a resposta a quem escreveu sai sempre. */
	public boolean proativoBloqueado() {
		Integer teto = limites.doCliente().mensagensPorHora();
		if (teto == null) {
			return false;
		}
		int enviadas = consumo.mensagensNaUltimaHora();
		if (enviadas < teto) {
			return false;
		}
		avisos.registrar(Tipo.MENSAGENS_POR_HORA, LocalDateTime.now(relogio).format(HORA), LIMITE_ATINGIDO, BigDecimal.valueOf(enviadas),
				BigDecimal.valueOf(teto));
		return true;
	}

	/** Quando a janela de uma hora volta a ter vaga (para adiar o lote até lá); vazio se não há como saber. */
	public Optional<LocalDateTime> proativoLiberadoEm() {
		Integer teto = limites.doCliente().mensagensPorHora();
		return teto == null ? Optional.empty() : consumo.vagaDeMensagemEm(teto);
	}

	/** Os itens de envio em massa reservados hoje chegaram ao teto do dia: o lote é adiado para a próxima abertura da janela. */
	public boolean envioEmMassaBloqueado() {
		Integer teto = limites.doCliente().envioEmMassaPorDia();
		if (teto == null) {
			return false;
		}
		int hoje = consumo.envioEmMassaHoje();
		if (hoje < teto) {
			return false;
		}
		avisos.registrar(Tipo.ENVIO_EM_MASSA_DIA, LocalDate.now(relogio).toString(), LIMITE_ATINGIDO, BigDecimal.valueOf(hoje), BigDecimal.valueOf(teto));
		return true;
	}
}
