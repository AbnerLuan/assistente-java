package br.com.confirmia.assistente.base.cliente;

import java.io.IOException;
import java.util.regex.Pattern;

import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * A versão da última migração que está no classpath (a maior {@code V<n>__*.sql}). Os testes de migração e de volta conferem "o banco migrado está na última" por aqui, em vez de um número
 * escrito à mão: a migração nova de uma frente não obriga a mexer em dezenas de testes, e as frentes em paralelo não se chocam nesse número.
 */
public final class UltimaMigracao {

	/** A maior versão e quantas migrações há (as duas podem diferir enquanto uma frente reserva um número). */
	public static final String VERSAO;
	public static final int TOTAL;

	static {
		int[] lido = ler();
		VERSAO = Integer.toString(lido[0]);
		TOTAL = lido[1];
	}

	private UltimaMigracao() {
	}

	/** A maior versão no classpath abaixo de {@code versao} (a imagem anterior à migração dada; pula a reservada por outra frente que ainda não entrou na árvore). */
	public static String anteriorA(int versao) {
		var padrao = Pattern.compile("V(\\d+)__.*\\.sql");
		int maior = 0;
		try {
			for (var recurso : new PathMatchingResourcePatternResolver().getResources("classpath:db/migration/V*__*.sql")) {
				var achou = padrao.matcher(String.valueOf(recurso.getFilename()));
				if (achou.matches() && Integer.parseInt(achou.group(1)) < versao) {
					maior = Math.max(maior, Integer.parseInt(achou.group(1)));
				}
			}
		}
		catch (IOException falha) {
			throw new IllegalStateException("não li as migrações do classpath", falha);
		}
		return Integer.toString(maior);
	}

	private static int[] ler() {
		var padrao = Pattern.compile("V(\\d+)__.*\\.sql");
		int maior = 0;
		int total = 0;
		try {
			for (var recurso : new PathMatchingResourcePatternResolver().getResources("classpath:db/migration/V*__*.sql")) {
				var achou = padrao.matcher(String.valueOf(recurso.getFilename()));
				if (achou.matches()) {
					total++;
					maior = Math.max(maior, Integer.parseInt(achou.group(1)));
				}
			}
		}
		catch (IOException falha) {
			throw new IllegalStateException("não li as migrações do classpath", falha);
		}
		return new int[]{maior, total};
	}
}
