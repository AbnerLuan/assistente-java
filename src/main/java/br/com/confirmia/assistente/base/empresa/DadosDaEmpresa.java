package br.com.confirmia.assistente.base.empresa;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

/**
 * {@code assistente.empresa.*} (spec CN, CN2; o bean vem de {@link ConfigDaIdentificacao}): a fonte única dos dados da empresa. O padrão é o do cartão do CNPJ ({@link #PADRAO}), repetido em {@code application.properties}
 * (um teste confere que os dois são iguais); cada campo pode ser sobrescrito por variável de ambiente ({@code ASSISTENTE_EMPRESA_CNPJ} etc.). Campo vazio volta ao padrão; CNPJ ou
 * e-mail fora do formato derrubam a subida.
 *
 * @param razaoSocial como aparece nos textos ("Deu Retorno Ltda")
 * @param cnpj formatado (00.000.000/0000-00)
 * @param endereco a sede numa linha curta, para rodapé
 * @param cidade a cidade da sede com a UF, para o rodapé dos e-mails
 * @param email o e-mail de contato (o mesmo dos termos)
 */
public record DadosDaEmpresa(String razaoSocial, String cnpj, String endereco, String cidade, String email) {

	// Antes do PADRAO: a inicialização estática segue a ordem do arquivo
	private static final Pattern CNPJ = Pattern.compile("[0-9]{2}\\.[0-9]{3}\\.[0-9]{3}/[0-9]{4}-[0-9]{2}");
	private static final Pattern EMAIL = Pattern.compile("[^@\\s]+@[^@\\s]+\\.[^@\\s]+");

	public static final DadosDaEmpresa PADRAO = new DadosDaEmpresa("Deu Retorno Ltda", "70.626.908/0001-90",
			"Av. Sete de Setembro, 5388, cj. 903, Batel, Curitiba/PR", "Curitiba/PR", "contato@deuretorno.com.br");

	public DadosDaEmpresa {
		if (!CNPJ.matcher(cnpj).matches()) {
			throw new IllegalArgumentException("assistente.empresa.cnpj precisa estar no formato 00.000.000/0000-00");
		}
		if (!EMAIL.matcher(email).matches()) {
			throw new IllegalArgumentException("assistente.empresa.email precisa ser um e-mail");
		}
		for (String campo : new String[]{razaoSocial, endereco, cidade}) {
			if (campo.isBlank() || campo.length() > 200 || campo.chars().anyMatch(Character::isISOControl)) {
				throw new IllegalArgumentException("assistente.empresa: razão social, endereço e cidade precisam de texto de uma linha");
			}
		}
	}

	/** O campo ausente ou vazio fica com o padrão (os testes têm o próprio application.properties, sem estas chaves). */
	public static DadosDaEmpresa ligar(@Nullable String razaoSocial, @Nullable String cnpj, @Nullable String endereco, @Nullable String cidade,
			@Nullable String email) {
		return new DadosDaEmpresa(ou(razaoSocial, PADRAO.razaoSocial), ou(cnpj, PADRAO.cnpj), ou(endereco, PADRAO.endereco), ou(cidade, PADRAO.cidade),
				ou(email, PADRAO.email));
	}

	private static String ou(@Nullable String valor, String padrao) {
		return valor == null || valor.isBlank() ? padrao : valor.strip();
	}

	/** A linha do rodapé dos e-mails: "Deu Retorno Ltda · CNPJ 70.626.908/0001-90 · Curitiba/PR". */
	public String linhaDoEmail() {
		return razaoSocial + " · CNPJ " + cnpj + " · " + cidade;
	}

	/** O bloco {@code empresa} de {@code GET /api/conta/config}: público, sem autenticação e sem dado pessoal. */
	public Map<String, Object> paraATela() {
		var saida = new LinkedHashMap<String, Object>();
		saida.put("razao_social", razaoSocial);
		saida.put("cnpj", cnpj);
		saida.put("endereco", endereco);
		saida.put("email", email);
		return saida;
	}
}
