package br.com.confirmia.assistente.cliente;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import br.com.confirmia.assistente.base.seguranca.CatalogoDePermissoes;
import br.com.confirmia.assistente.base.seguranca.FuncoesDoCliente;
import br.com.confirmia.assistente.base.seguranca.Permissoes;

/**
 * Os perfis prontos da equipe da clínica (spec P, P4, D16): em vez da grade de funções, o responsável escolhe entre Recepção e Gestão. O {@code responsavel} (a regra única de {@link Permissoes#ehResponsavel}: quem tem
 * {@code atendimento_exclusao} editar) vem da conta e nunca se concede por aqui; qualquer outra grade (criada pela equipe em {@code /api/usuarios}) aparece como
 * {@code personalizado}. As grades nunca levam função técnica (D5): a conferência da classe recusa a subida se alguém as puser.
 */
final class PerfisDaEquipe {

	static final String RECEPCAO = "recepcao";
	static final String GESTAO = "gestao";
	static final String RESPONSAVEL = "responsavel";
	static final String PERSONALIZADO = "personalizado";
	/** O que o responsável pode conceder (o {@code responsavel} só é aceito para quem já o é, sem mudança). */
	static final List<String> CONCEDIVEIS = List.of(RECEPCAO, GESTAO);

	private static final Map<String, String> GRADE_DA_RECEPCAO = recepcao();
	private static final Map<String, String> GRADE_DA_GESTAO = gestao();

	static {
		for (var grade : List.of(GRADE_DA_RECEPCAO, GRADE_DA_GESTAO)) {
			for (String funcao : grade.keySet()) {
				if (FuncoesDoCliente.tecnica(funcao)) {
					throw new IllegalStateException("perfil da equipe com função técnica: " + funcao);
				}
			}
		}
	}

	private PerfisDaEquipe() {
	}

	/** Recepção: atende as conversas, responde, vê a fila, os bloqueios e os números do Início, e opera a agenda. */
	private static Map<String, String> recepcao() {
		var grade = new LinkedHashMap<String, String>();
		grade.put("atendimento_indicadores", CatalogoDePermissoes.VER);
		grade.put("atendimento_conversas", CatalogoDePermissoes.EDITAR);
		grade.put("atendimento_envio", CatalogoDePermissoes.EDITAR);
		grade.put("atendimento_fila", CatalogoDePermissoes.VER);
		grade.put("atendimento_bloqueios", CatalogoDePermissoes.VER);
		// AG3 (DAG3.1): a recepção opera o calendário da agenda
		grade.put("agenda", CatalogoDePermissoes.EDITAR);
		return grade;
	}

	/** Gestão: tudo da recepção, mais configurar a IA, os números e os bloqueios, e ver a conta (a função {@code conta} entra quando a C1 a trouxer ao catálogo). */
	private static Map<String, String> gestao() {
		var grade = new LinkedHashMap<>(recepcao());
		grade.put("cliente_config", CatalogoDePermissoes.EDITAR);
		grade.put("numeros", CatalogoDePermissoes.EDITAR);
		grade.put("atendimento_bloqueios", CatalogoDePermissoes.EDITAR);
		if (CatalogoDePermissoes.FUNCOES.containsKey("conta")) {
			grade.put("conta", CatalogoDePermissoes.VER);
		}
		return grade;
	}

	/** A grade do perfil concedível ({@link #CONCEDIVEIS}). */
	static Map<String, String> grade(String perfil) {
		return switch (perfil) {
			case RECEPCAO -> GRADE_DA_RECEPCAO;
			case GESTAO -> GRADE_DA_GESTAO;
			default -> throw new IllegalArgumentException("perfil que não se concede: " + perfil);
		};
	}

	/** O perfil de uma grade efetiva (já sem as funções técnicas). */
	static String perfilDe(Map<String, String> efetivas) {
		if (Permissoes.ehResponsavel(efetivas)) {
			return RESPONSAVEL;
		}
		if (efetivas.equals(GRADE_DA_RECEPCAO)) {
			return RECEPCAO;
		}
		if (efetivas.equals(GRADE_DA_GESTAO)) {
			return GESTAO;
		}
		return PERSONALIZADO;
	}

	/** Toda função e nível de {@code alvo} está dentro do que {@code quem} tem? (Ninguém concede, nem mexe em, o que está acima do que ele mesmo tem.) */
	static boolean cabeEm(Map<String, String> alvo, Map<String, String> quem) {
		for (var e : alvo.entrySet()) {
			String dele = quem.get(e.getKey());
			if (dele == null || CatalogoDePermissoes.NIVEIS.indexOf(dele) < CatalogoDePermissoes.NIVEIS.indexOf(e.getValue())) {
				return false;
			}
		}
		return true;
	}
}
