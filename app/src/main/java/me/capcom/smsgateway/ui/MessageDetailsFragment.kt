package me.capcom.smsgateway.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.DividerItemDecoration
import me.capcom.smsgateway.R
import me.capcom.smsgateway.databinding.FragmentMessageDetailsBinding
import me.capcom.smsgateway.domain.MessageContent
import me.capcom.smsgateway.modules.messages.data.Message
import me.capcom.smsgateway.modules.messages.vm.MessageDetailsViewModel
import me.capcom.smsgateway.ui.adapters.MessageRecipientsAdapter
import org.koin.androidx.viewmodel.ext.android.viewModel
import java.text.DateFormat

class MessageDetailsFragment : Fragment() {
    private val viewModel: MessageDetailsViewModel by viewModel()
    private var _binding: FragmentMessageDetailsBinding? = null
    private val binding get() = _binding!!

    private val id: String
        get() = requireNotNull(requireArguments().getString(ARG_ID)) { "id is null" }

    private val recipientsAdapter by lazy { MessageRecipientsAdapter() }

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        // Inflate the layout for this fragment
        _binding = FragmentMessageDetailsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.recyclerViewRecipients.adapter = recipientsAdapter
        binding.recyclerViewRecipients.addItemDecoration(
            DividerItemDecoration(requireContext(), DividerItemDecoration.VERTICAL)
        )

        // PL-Med W13: data i stan po polsku w naglowku, ID mniejsza czcionka, sama tresc wiadomosci
        viewModel.message.observe(viewLifecycleOwner) {
            binding.textMessageDate.text =
                DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
                    .format(it.message.createdAt)
            binding.textMessageId.text = getString(R.string.plmed_msg_id, it.message.id)
            binding.textMessage.text = contentText(it.message)
            binding.textMessageState.setText(PlmedMessageTexts.stateText(it.state))
            recipientsAdapter.isEncrypted = it.message.isEncrypted
            recipientsAdapter.submitList(it.recipients)
        }
        viewModel.get(id)
    }

    /** Tresc do wyswietlenia: tekst SMS-a; zaszyfrowana - etykieta; Data i MMS - etykieta typu i to, co czytelne. */
    private fun contentText(message: Message): String {
        val encrypted = getString(R.string.plmed_msg_encrypted)
        return when (val content = message.content) {
            is MessageContent.Text ->
                if (message.isEncrypted) encrypted else content.text

            is MessageContent.Data -> listOf(
                getString(R.string.plmed_msg_type_data),
                if (message.isEncrypted) encrypted else content.toString(),
            ).joinToString("\n")

            is MessageContent.Mms -> {
                val lines = mutableListOf(getString(R.string.plmed_msg_type_mms))
                if (message.isEncrypted) {
                    lines.add(encrypted)
                } else {
                    content.subject?.takeIf { it.isNotBlank() }?.let { lines.add(it) }
                    content.text?.takeIf { it.isNotBlank() }?.let { lines.add(it) }
                }
                if (content.attachments.isNotEmpty()) {
                    lines.add(getString(R.string.plmed_msg_attachments, content.attachments.size))
                }
                lines.joinToString("\n")
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    companion object {
        private const val ARG_ID = "id"
        fun newInstance(id: String) =
            MessageDetailsFragment().apply {
                arguments = Bundle().apply {
                    putString(ARG_ID, id)
                }
            }
    }
}
