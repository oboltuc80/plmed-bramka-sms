package me.capcom.smsgateway.ui.adapters

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import me.capcom.smsgateway.R
import me.capcom.smsgateway.data.entities.MessageRecipient
import me.capcom.smsgateway.databinding.ItemMessageRecipientBinding
import me.capcom.smsgateway.domain.ProcessingState
import me.capcom.smsgateway.ui.PlmedMessageTexts
import me.capcom.smsgateway.ui.styles.color

/**
 * Odbiorcy w szczegolach wiadomosci. PL-Med W13: numer, stan po polsku, przy stanie Failed blad po polsku,
 * a pod nim mniejsza czcionka oryginalny kod (np. RESULT_ERROR_LIMIT_EXCEEDED) albo zapisany tekst.
 */
class MessageRecipientsAdapter :
    ListAdapter<MessageRecipient, MessageRecipientsAdapter.RecipientViewHolder>(
        RecipientsDiffCallback()
    ) {

    /** Wiadomosc zaszyfrowana - numery w bazie tez sa zaszyfrowane. Ustawiane przed submitList. */
    var isEncrypted: Boolean = false

    override fun onCreateViewHolder(
        parent: ViewGroup,
        viewType: Int
    ): RecipientViewHolder {
        return RecipientViewHolder.create(parent)
    }

    override fun onBindViewHolder(holder: RecipientViewHolder, position: Int) {
        val message = getItem(position)

        holder.bind(message, isEncrypted)
    }

    class RecipientViewHolder(private val binding: ItemMessageRecipientBinding) :
        RecyclerView.ViewHolder(binding.root) {
        fun bind(recipient: MessageRecipient, isEncrypted: Boolean) {
            val context = binding.root.context

            binding.textViewPhone.text = if (isEncrypted) {
                context.getString(R.string.plmed_msg_number_encrypted)
            } else {
                recipient.phoneNumber
            }
            binding.textViewState.setText(PlmedMessageTexts.stateText(recipient.state))
            binding.imageViewState.setColorFilter(recipient.state.color)

            // Blad po polsku tylko przy stanie Failed; przy innych stanach zapisany tekst bywa uwaga
            // z raportu doreczenia (np. Delivered z kodem SC) - wtedy tylko oryginal mniejsza czcionka.
            val error = PlmedMessageTexts.errorText(recipient.error)
            val failedText = error?.takeIf { recipient.state == ProcessingState.Failed }
            binding.textViewError.isVisible = failedText != null
            if (failedText != null) {
                binding.textViewError.setText(failedText.textRes)
            } else {
                binding.textViewError.text = null
            }
            binding.textViewErrorCode.isVisible = error != null
            binding.textViewErrorCode.text = error?.detail
        }

        companion object {
            fun create(parent: ViewGroup): RecipientViewHolder {
                return RecipientViewHolder(
                    ItemMessageRecipientBinding.inflate(
                        LayoutInflater.from(parent.context), parent, false
                    )
                )
            }
        }
    }

    class RecipientsDiffCallback :
        androidx.recyclerview.widget.DiffUtil.ItemCallback<MessageRecipient>() {
        override fun areItemsTheSame(
            oldItem: MessageRecipient,
            newItem: MessageRecipient
        ): Boolean {
            return oldItem.phoneNumber == newItem.phoneNumber
        }

        override fun areContentsTheSame(
            oldItem: MessageRecipient,
            newItem: MessageRecipient
        ): Boolean {
            return oldItem == newItem
        }
    }
}
