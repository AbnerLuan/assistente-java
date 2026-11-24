package br.com.confirmia.assistente.custos;

import java.math.BigInteger;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.texto.PythonTexto;
import tools.jackson.databind.JsonNode;

/**
 * A tabela de preços e o custo de uma chamada (custos.py:10-80), na mesma ordem de operações do Python em {@code double}: o
 * valor gravado em {@code uso.custo_usd} é bit a bit o do Python. Modelo desconhecido usa o máximo de cada coluna e avisa uma
 * vez por modelo (por instância).
 */
@Component
public class TabelaDePrecos {

	private static final Logger log = LoggerFactory.getLogger(TabelaDePrecos.class);

	/** US$ por milhão de tokens. */
	public record Preco(double entrada, double cacheGravado, double cacheLido, double saida) {
	}

	/** Conferidos em 12/10/2026 (custos.py:21-36). */
	public static final Map<String, Preco> PRECOS = precos();
	/** US$ 10 por mil buscas. */
	public static final double PRECO_BUSCA_WEB = 10.0 / 1000;

	/** O mais longo primeiro: claude-opus-5-5 casa antes de claude-opus-5. */
	private static final List<String> PREFIXOS = PRECOS.keySet().stream()
			.sorted(Comparator.comparingInt(String::length).reversed()).toList();
	private static final Preco PRECO_DESCONHECIDO = new Preco(
			PRECOS.values().stream().mapToDouble(Preco::entrada).max().orElseThrow(),
			PRECOS.values().stream().mapToDouble(Preco::cacheGravado).max().orElseThrow(),
			PRECOS.values().stream().mapToDouble(Preco::cacheLido).max().orElseThrow(),
			PRECOS.values().stream().mapToDouble(Preco::saida).max().orElseThrow());

	private final Set<String> avisados = ConcurrentHashMap.newKeySet();

	public TabelaDePrecos() {
	}

	private static Map<String, Preco> precos() {
		var m = new LinkedHashMap<String, Preco>();
		m.put("claude-fable-5-1", new Preco(10, 12.50, 0.25, 50));
		m.put("claude-fable-5", new Preco(10, 12.50, 1.00, 50));
		m.put("claude-opus-5-5", new Preco(4, 5, 0.20, 20));
		m.put("claude-opus-5", new Preco(5, 6.25, 0.50, 25));
		m.put("claude-opus-4-8", new Preco(5, 6.25, 0.50, 25));
		m.put("claude-opus-4-7", new Preco(5, 6.25, 0.50, 25));
		m.put("claude-opus-4-6", new Preco(5, 6.25, 0.50, 25));
		m.put("claude-opus-4-5", new Preco(5, 6.25, 0.50, 25));
		m.put("claude-sonnet-5-5", new Preco(2, 2.50, 0.10, 10));
		m.put("claude-sonnet-5", new Preco(2, 2.50, 0.20, 10));
		m.put("claude-sonnet-4-6", new Preco(3, 3.75, 0.30, 15));
		m.put("claude-sonnet-4-5", new Preco(3, 3.75, 0.30, 15));
		m.put("claude-haiku-5-5", new Preco(0.10, 0.125, 0.01, 0.50));
		m.put("claude-haiku-4-5", new Preco(1, 1.25, 0.10, 5));
		return java.util.Collections.unmodifiableMap(m);
	}

	public Preco precoDoModelo(String modelo) {
		for (String prefixo : PREFIXOS) {
			// Sufixo de data (claude-haiku-4-5-20251001) casa; claude-opus-50 não casaria com claude-opus-5
			if (modelo.equals(prefixo) || modelo.startsWith(prefixo + "-")) {
				return PRECOS.get(prefixo);
			}
		}
		if (avisados.add(modelo)) {
			log.warn("Modelo {} sem preço na tabela: custo calculado pelo preço mais caro", PythonTexto.repr(modelo));
		}
		return PRECO_DESCONHECIDO;
	}

	/** Aceita {@code usage} null (tudo zero). */
	public double custoUsd(String modelo, JsonNode usage) {
		Preco preco = precoDoModelo(modelo);
		ContagensDeUso n = ContagensDeUso.de(usage);
		double tokens = real(n.tokensEntrada()) * preco.entrada() + real(n.tokensCacheGravado()) * preco.cacheGravado()
				+ real(n.tokensCacheLido()) * preco.cacheLido() + real(n.tokensSaida()) * preco.saida();
		return tokens / 1_000_000 + real(n.buscasWeb()) * PRECO_BUSCA_WEB;
	}

	private static double real(BigInteger n) {
		return n.doubleValue();
	}
}
