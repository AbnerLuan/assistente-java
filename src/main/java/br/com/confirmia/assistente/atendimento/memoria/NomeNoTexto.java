package br.com.confirmia.assistente.atendimento.memoria;

import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.atendimento.ConversaDoModulo;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * A única variável de memória que vai a texto padronizado (spec M, M3): {@code {nome}} (também {@code {Nome}} e {@code { nome }}) nas retomadas e no envio em massa, com o nome
 * preferido do contato e, na falta, o primeiro nome dele no WhatsApp. Nenhum outro fato (interesse, histórico, resumo) vira variável: o texto padronizado não expõe a memória.
 * Com a chave geral desligada o texto segue intacto, byte a byte (o {@code {nome}} fica como foi escrito). Sem nome nenhum, {@code {nome}} some junto com a vírgula e o espaço que
 * vêm antes ("Oi, {nome}!" vira "Oi!", sem engolir quebra de linha); se o texto fica vazio (era só a variável), {@link #aplicar} devolve nulo e quem envia pula o item.
 */
@Component
@NoPerfilAtendimento
public class NomeNoTexto {

	public static final String VARIAVEL = "{nome}";
	/** Variáveis de memória que o texto em massa não aceita (a única é {nome}). */
	private static final List<String> RECUSADAS = List.of("interesse", "interesses", "fato", "fatos", "sobre", "resumo", "memoria", "historico", "servico",
			"servicos",
			"preferencia", "objecao", "proximo_passo");
	private static final Pattern VARIAVEL_DE_MEMORIA = Pattern.compile("\\{\\s*(" + String.join("|", RECUSADAS) + ")\\s*\\}", Pattern.CASE_INSENSITIVE);
	private static final Pattern NOME = Pattern.compile("\\{\\s*nome\\s*\\}", Pattern.CASE_INSENSITIVE);
	private static final Pattern SEM_NOME = Pattern.compile("[, \\t]*\\{\\s*nome\\s*\\}", Pattern.CASE_INSENSITIVE);

	private final MemoriaDoContato memoria;

	NomeNoTexto(MemoriaDoContato memoria) {
		this.memoria = memoria;
	}

	/** O texto tem alguma variável de memória além de {nome}? Só vale com a chave geral ligada (desligada, o texto é o de sempre). */
	public boolean temOutraVariavelDeMemoria(String texto) {
		return memoria.chaveAtiva() && VARIAVEL_DE_MEMORIA.matcher(texto.toLowerCase(Locale.ROOT)).find();
	}

	/** O texto tem {nome}? */
	public boolean temNome(String texto) {
		return NOME.matcher(texto).find();
	}

	/** O texto com {nome} trocado para a conversa; sem a chave ou sem {nome}, o mesmo texto. Nulo se o texto ficou vazio (era só {nome} e não há nome). */
	public @Nullable String aplicar(String texto, ConversaDoModulo conversa) {
		if (!memoria.chaveAtiva() || !temNome(texto)) {
			return texto;
		}
		@Nullable
		String nome = memoria.nomePreferido(conversa.id(), conversa.numeroId());
		if (nome == null) {
			nome = memoria.nomeNoWhatsapp(conversa.id(), conversa.apelido());
		}
		if (nome == null) {
			String sem = SEM_NOME.matcher(texto).replaceAll("").strip();
			return sem.isEmpty() ? null : sem;
		}
		return NOME.matcher(texto).replaceAll(Matcher.quoteReplacement(nome));
	}
}
